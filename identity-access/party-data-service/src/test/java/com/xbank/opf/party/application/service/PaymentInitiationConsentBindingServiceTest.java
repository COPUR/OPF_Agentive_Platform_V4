package com.xbank.opf.party.application.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.xbank.opf.party.domain.model.Consent;
import com.xbank.opf.party.domain.model.ConsentStatus;
import com.xbank.opf.party.domain.model.PaymentConsentBindingAuditRecord;
import com.xbank.opf.party.domain.model.PaymentConsentBindingException;
import com.xbank.opf.party.domain.model.PaymentInitiationBindingRequest;
import com.xbank.opf.party.domain.model.PaymentInitiationReceipt;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryConsentRepository;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryPaymentConsentBindingAuditAdapter;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryPaymentInitiationBindingAdapter;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class PaymentInitiationConsentBindingServiceTest {

    private MutableClock clock;
    private InMemoryConsentRepository consentRepository;
    private ConsentManagementService consentService;
    private InMemoryPaymentInitiationBindingAdapter bindingAdapter;
    private InMemoryPaymentConsentBindingAuditAdapter auditAdapter;
    private PaymentInitiationConsentBindingService service;

    @BeforeEach
    void setUp() {
        clock = new MutableClock(Instant.parse("2026-12-30T01:00:00Z"));
        consentRepository = new InMemoryConsentRepository();
        consentService = new ConsentManagementService(consentRepository, clock, Duration.ofHours(1));
        bindingAdapter = new InMemoryPaymentInitiationBindingAdapter();
        auditAdapter = new InMemoryPaymentConsentBindingAuditAdapter();
        service = new PaymentInitiationConsentBindingService(
                consentRepository,
                bindingAdapter,
                auditAdapter,
                clock
        );
    }

    @Test
    void bindsSingleUseConsentAndReturnsIdempotentReceiptOnIdenticalRetry() {
        Consent consent = consentService.createConsent("payments", Duration.ofMinutes(30));
        consentService.authorizeConsent(consent.consentId());

        PaymentInitiationBindingRequest req = new PaymentInitiationBindingRequest(
                consent.consentId(),
                "idem-pisp-001",
                "AE070331234567890123456",
                new BigDecimal("250.00"),
                "AED",
                "tpp-pisp-01",
                consent.consentId(),
                "corr-pisp-01"
        );

        PaymentInitiationReceipt first = service.initiatePayment(req);
        assertNotNull(first.paymentId());
        assertNotNull(first.auditId());
        assertEquals("INITIATED", first.status());
        assertEquals(consent.consentId(), first.consentId());

        // Identical idempotent retry returns exact same receipt without double payment
        PaymentInitiationReceipt retry = service.initiatePayment(req);
        assertEquals(first.paymentId(), retry.paymentId());
        assertEquals(first.payloadFingerprint(), retry.payloadFingerprint());

        List<PaymentConsentBindingAuditRecord> audits = auditAdapter.findByConsentId(consent.consentId());
        assertEquals(2, audits.size());
        assertEquals(PaymentConsentBindingAuditRecord.Outcome.GRANTED, audits.get(0).outcome());
        assertEquals(PaymentConsentBindingAuditRecord.Outcome.IDEMPOTENT_REPLAY, audits.get(1).outcome());
    }

    @Test
    void rejectsReplayedSingleUseConsentWithNewIdempotencyKeyAndAudits() {
        Consent consent = consentService.createConsent("payments", Duration.ofMinutes(30));
        consentService.authorizeConsent(consent.consentId());

        PaymentInitiationBindingRequest firstReq = new PaymentInitiationBindingRequest(
                consent.consentId(), "idem-pisp-100", "AE070331234567890123456",
                new BigDecimal("100.00"), "AED", "tpp-pisp-01", consent.consentId(), "corr-pisp-100");
        PaymentInitiationReceipt receipt = service.initiatePayment(firstReq);

        // Replay with a different idempotency key against the already-consumed single-use consent -> fail closed
        PaymentInitiationBindingRequest replayReq = new PaymentInitiationBindingRequest(
                consent.consentId(), "idem-pisp-101", "AE070331234567890123456",
                new BigDecimal("100.00"), "AED", "tpp-pisp-01", consent.consentId(), "corr-pisp-101");

        PaymentConsentBindingException ex = assertThrows(
                PaymentConsentBindingException.class,
                () -> service.initiatePayment(replayReq)
        );
        assertEquals("CONSENT_ALREADY_CONSUMED", ex.reasonCode());
        assertNotNull(ex.auditId());
        assertEquals(receipt.paymentId(), bindingAdapter.findConsumedByConsentId(consent.consentId()).orElseThrow().paymentId());

        // Replay same idempotency key with mutated amount -> IDEMPOTENCY_PAYLOAD_MISMATCH
        PaymentInitiationBindingRequest mutatedReq = new PaymentInitiationBindingRequest(
                consent.consentId(), "idem-pisp-100", "AE070331234567890123456",
                new BigDecimal("999.00"), "AED", "tpp-pisp-01", consent.consentId(), "corr-pisp-102");
        PaymentConsentBindingException exMismatch = assertThrows(
                PaymentConsentBindingException.class,
                () -> service.initiatePayment(mutatedReq)
        );
        assertEquals("IDEMPOTENCY_PAYLOAD_MISMATCH", exMismatch.reasonCode());
        assertEquals(3, auditAdapter.findByConsentId(consent.consentId()).size());
    }

    @Test
    void failsClosedOnMismatchedTokenExpiredRevokedWrongScopeOrMalformedRequests() {
        Consent paymentConsent = consentService.createConsent("payments", Duration.ofMinutes(5));
        consentService.authorizeConsent(paymentConsent.consentId());

        // Token bound to a different consent_id -> CONSENT_TOKEN_MISMATCH
        PaymentInitiationBindingRequest tokenMismatch = new PaymentInitiationBindingRequest(
                paymentConsent.consentId(), "idem-m1", "AE070331234567890123456",
                new BigDecimal("50.00"), "AED", "tpp-pisp-01", "c-other-consent", "corr-m1");
        assertEquals("CONSENT_TOKEN_MISMATCH", assertThrows(
                PaymentConsentBindingException.class, () -> service.initiatePayment(tokenMismatch)).reasonCode());

        // Consent with only accounts scope (not payments) -> CONSENT_SCOPE_INSUFFICIENT
        Consent aispConsent = consentService.createConsent("accounts", Duration.ofMinutes(30));
        consentService.authorizeConsent(aispConsent.consentId());
        PaymentInitiationBindingRequest wrongScope = new PaymentInitiationBindingRequest(
                aispConsent.consentId(), "idem-m2", "AE070331234567890123456",
                new BigDecimal("50.00"), "AED", "tpp-pisp-01", aispConsent.consentId(), "corr-m2");
        assertEquals("CONSENT_SCOPE_INSUFFICIENT", assertThrows(
                PaymentConsentBindingException.class, () -> service.initiatePayment(wrongScope)).reasonCode());

        // Awaiting authorisation consent -> CONSENT_NOT_AUTHORISED
        Consent awaiting = consentService.createConsent("payments", Duration.ofMinutes(30));
        PaymentInitiationBindingRequest awaitingReq = new PaymentInitiationBindingRequest(
                awaiting.consentId(), "idem-m3", "AE070331234567890123456",
                new BigDecimal("50.00"), "AED", "tpp-pisp-01", awaiting.consentId(), "corr-m3");
        assertEquals("CONSENT_NOT_AUTHORISED", assertThrows(
                PaymentConsentBindingException.class, () -> service.initiatePayment(awaitingReq)).reasonCode());

        // Revoked consent -> CONSENT_REVOKED
        consentService.authorizeConsent(awaiting.consentId());
        consentService.revokeConsent(awaiting.consentId());
        assertEquals("CONSENT_REVOKED", assertThrows(
                PaymentConsentBindingException.class, () -> service.initiatePayment(awaitingReq)).reasonCode());

        // Expired consent -> CONSENT_EXPIRED
        clock.advance(Duration.ofMinutes(10));
        PaymentInitiationBindingRequest expiredReq = new PaymentInitiationBindingRequest(
                paymentConsent.consentId(), "idem-m4", "AE070331234567890123456",
                new BigDecimal("50.00"), "AED", "tpp-pisp-01", paymentConsent.consentId(), "corr-m4");
        assertEquals("CONSENT_EXPIRED", assertThrows(
                PaymentConsentBindingException.class, () -> service.initiatePayment(expiredReq)).reasonCode());
        assertEquals(ConsentStatus.EXPIRED, consentRepository.findById(paymentConsent.consentId()).orElseThrow().status());

        // Non-existent consent -> CONSENT_NOT_FOUND
        PaymentInitiationBindingRequest notFoundReq = new PaymentInitiationBindingRequest(
                "c-unknown-999", "idem-m5", "AE070331234567890123456",
                new BigDecimal("50.00"), "AED", "tpp-pisp-01", null, "corr-m5");
        assertEquals("CONSENT_NOT_FOUND", assertThrows(
                PaymentConsentBindingException.class, () -> service.initiatePayment(notFoundReq)).reasonCode());

        // Malformed request (zero amount / blank idempotency key) -> MALFORMED_REQUEST
        PaymentInitiationBindingRequest badAmount = new PaymentInitiationBindingRequest(
                paymentConsent.consentId(), " ", "AE070331234567890123456",
                BigDecimal.ZERO, "AED", "tpp-pisp-01", null, "corr-m6");
        assertEquals("MALFORMED_REQUEST", assertThrows(
                PaymentConsentBindingException.class, () -> service.initiatePayment(badAmount)).reasonCode());

        assertTrue(auditAdapter.findAll().size() >= 7);
    }

    private static final class MutableClock extends Clock {
        private Instant current;

        private MutableClock(Instant initial) {
            this.current = initial;
        }

        void advance(Duration delta) {
            this.current = this.current.plus(delta);
        }

        @Override
        public ZoneOffset getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(java.time.ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return current;
        }
    }
}
