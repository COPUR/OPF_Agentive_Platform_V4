package com.xbank.opf.party.application.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.xbank.opf.party.domain.model.Consent;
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
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class PaymentInitiationConsentBindingServiceTest {

    private static final Instant BASE_TIME = Instant.parse("2026-12-30T10:00:00Z");

    private InMemoryConsentRepository consentRepository;
    private ConsentManagementService consentService;
    private InMemoryPaymentInitiationBindingAdapter bindingAdapter;
    private InMemoryPaymentConsentBindingAuditAdapter auditAdapter;
    private PaymentInitiationConsentBindingService service;

    @BeforeEach
    void setUp() {
        Clock fixedClock = Clock.fixed(BASE_TIME, ZoneOffset.UTC);
        consentRepository = new InMemoryConsentRepository();
        consentService = new ConsentManagementService(consentRepository, fixedClock, Duration.ofMinutes(30));
        bindingAdapter = new InMemoryPaymentInitiationBindingAdapter();
        auditAdapter = new InMemoryPaymentConsentBindingAuditAdapter();
        service = new PaymentInitiationConsentBindingService(consentRepository, bindingAdapter, auditAdapter, fixedClock);
    }

    @Test
    void bindsAuthorizedSingleUseConsentAndReturnsOriginalReceiptOnIdempotentRetry() {
        Consent consent = consentService.createConsent("payments", Duration.ofHours(1));
        consentService.authorizeConsent(consent.consentId());

        PaymentInitiationReceipt initial = service.initiatePayment(new PaymentInitiationBindingRequest(
                consent.consentId(), "idem-001", "AE070331234567890123456",
                new BigDecimal("250.00"), "AED", "tpp-pisp-1", consent.consentId(), "ix-1"));

        assertFalse(initial.idempotentReplay());
        assertEquals("INITIATED", initial.status());
        assertEquals(consent.consentId(), initial.consentId());
        assertEquals("idem-001", initial.idempotencyKey());

        // Identical logical payload (250.0 vs 250.00, lowercase currency) with same Idempotency-Key -> safe replay
        PaymentInitiationReceipt retry = service.initiatePayment(new PaymentInitiationBindingRequest(
                consent.consentId(), "idem-001", "AE070331234567890123456",
                new BigDecimal("250.0"), "aed", "tpp-pisp-1", consent.consentId(), "ix-2"));

        assertTrue(retry.idempotentReplay());
        assertEquals(initial.paymentId(), retry.paymentId());
        assertEquals(initial.initiatedAt(), retry.initiatedAt());
        assertEquals(initial.payloadFingerprint(), retry.payloadFingerprint());
        assertNotEquals(initial.auditId(), retry.auditId());

        List<PaymentConsentBindingAuditRecord> byKey = auditAdapter.findByIdempotencyKey("idem-001");
        assertEquals(2, byKey.size());
        assertEquals(PaymentConsentBindingAuditRecord.Outcome.GRANTED, byKey.get(0).outcome());
        assertEquals(PaymentConsentBindingAuditRecord.Outcome.IDEMPOTENT_REPLAY, byKey.get(1).outcome());
    }

    @Test
    void rejectsIdempotencyKeyReuseWithMutatedPayloadAsConflictWithoutCorruptingOriginalReceipt() {
        Consent consent = consentService.createConsent("payments", Duration.ofHours(1));
        consentService.authorizeConsent(consent.consentId());

        PaymentInitiationReceipt initial = service.initiatePayment(new PaymentInitiationBindingRequest(
                consent.consentId(), "idem-tamper-01", "AE070331234567890123456",
                new BigDecimal("100.00"), "AED", "tpp-pisp-1", consent.consentId(), "ix-1"));

        PaymentConsentBindingException ex = assertThrows(PaymentConsentBindingException.class, () ->
                service.initiatePayment(new PaymentInitiationBindingRequest(
                        consent.consentId(), "idem-tamper-01", "AE070331234567890123456",
                        new BigDecimal("999.00"), "AED", "tpp-pisp-1", consent.consentId(), "ix-2")));

        assertEquals("IDEMPOTENCY_PAYLOAD_CONFLICT", ex.reasonCode());
        assertTrue(ex.isConflict());
        assertNotNull(ex.auditId());
        assertEquals(initial.paymentId(), bindingAdapter.findByIdempotencyKey("tpp-pisp-1", "idem-tamper-01").orElseThrow().paymentId());
        assertEquals(0, new BigDecimal("100.00").compareTo(bindingAdapter.findByConsentId(consent.consentId()).orElseThrow().amount()));
        assertEquals(PaymentConsentBindingAuditRecord.Outcome.DENIED, auditAdapter.findByConsentId(consent.consentId()).get(1).outcome());
    }

    @Test
    void scopesIdempotencyKeysPerClientSoDifferentTppCannotHarvestAnotherClientsReceipt() {
        Consent c1 = consentService.createConsent("payments", Duration.ofHours(1));
        consentService.authorizeConsent(c1.consentId());
        Consent c2 = consentService.createConsent("payments", Duration.ofHours(1));
        consentService.authorizeConsent(c2.consentId());

        PaymentInitiationReceipt r1 = service.initiatePayment(new PaymentInitiationBindingRequest(
                c1.consentId(), "shared-idem-key", "AE070331234567890123456",
                new BigDecimal("50.00"), "AED", "tpp-alpha", c1.consentId(), "ix-a"));
        PaymentInitiationReceipt r2 = service.initiatePayment(new PaymentInitiationBindingRequest(
                c2.consentId(), "shared-idem-key", "AE070331234567890123456",
                new BigDecimal("50.00"), "AED", "tpp-beta", c2.consentId(), "ix-b"));

        assertNotEquals(r1.paymentId(), r2.paymentId());
        assertFalse(r1.idempotentReplay());
        assertFalse(r2.idempotentReplay());
    }

    @Test
    void rejectsReplayOfConsumedConsentWithDifferentIdempotencyKey() {
        Consent consent = consentService.createConsent("payments", Duration.ofHours(1));
        consentService.authorizeConsent(consent.consentId());

        service.initiatePayment(new PaymentInitiationBindingRequest(
                consent.consentId(), "idem-first", "AE070331234567890123456",
                new BigDecimal("120.00"), "AED", "tpp-pisp-1", consent.consentId(), "ix-1"));

        PaymentConsentBindingException ex = assertThrows(PaymentConsentBindingException.class, () ->
                service.initiatePayment(new PaymentInitiationBindingRequest(
                        consent.consentId(), "idem-second", "AE070331234567890123456",
                        new BigDecimal("120.00"), "AED", "tpp-pisp-1", consent.consentId(), "ix-2")));

        assertEquals("CONSENT_ALREADY_CONSUMED", ex.reasonCode());
        assertFalse(ex.isConflict());
        assertNotNull(ex.auditId());
    }

    @Test
    void rejectsMissingFieldsMismatchedTokenMissingConsentRevokedExpiredUnauthorizedAndWrongScope() {
        // Null request
        PaymentConsentBindingException nullReq = assertThrows(PaymentConsentBindingException.class, () ->
                service.initiatePayment(null));
        assertEquals("INVALID_PAYMENT_REQUEST", nullReq.reasonCode());

        // Null-field fingerprint normalization and unavailable digest guard
        PaymentInitiationBindingRequest sparse = new PaymentInitiationBindingRequest(
                null, null, null, null, null, null, null, null);
        assertEquals(64, sparse.payloadFingerprint().length());
        assertThrows(IllegalStateException.class, () ->
                PaymentInitiationBindingRequest.digestHex("probe", "NO_SUCH_DIGEST_ALGO"));

        // Missing idempotency key
        PaymentConsentBindingException missingKey = assertThrows(PaymentConsentBindingException.class, () ->
                service.initiatePayment(new PaymentInitiationBindingRequest(
                        "c-1", " ", "AE070331234567890123456", new BigDecimal("10.00"), "AED", "tpp-1", "c-1", "ix-0")));
        assertEquals("IDEMPOTENCY_KEY_REQUIRED", missingKey.reasonCode());

        // Invalid payload (non-positive amount / invalid currency / missing creditor)
        PaymentConsentBindingException badAmount = assertThrows(PaymentConsentBindingException.class, () ->
                service.initiatePayment(new PaymentInitiationBindingRequest(
                        "c-1", "idem-bad", "AE070331234567890123456", BigDecimal.ZERO, "AED", "tpp-1", "c-1", "ix-0")));
        assertEquals("INVALID_PAYMENT_REQUEST", badAmount.reasonCode());
        PaymentConsentBindingException badCurrency = assertThrows(PaymentConsentBindingException.class, () ->
                service.initiatePayment(new PaymentInitiationBindingRequest(
                        "c-1", "idem-bad2", "AE070331234567890123456", new BigDecimal("10.00"), "US", "tpp-1", "c-1", "ix-0")));
        assertEquals("INVALID_PAYMENT_REQUEST", badCurrency.reasonCode());

        // Token bound consent mismatch
        PaymentConsentBindingException mismatch = assertThrows(PaymentConsentBindingException.class, () ->
                service.initiatePayment(new PaymentInitiationBindingRequest(
                        "c-target", "idem-m", "AE070331234567890123456", new BigDecimal("10.00"), "AED", "tpp-1", "c-other", "ix-m")));
        assertEquals("CONSENT_TOKEN_MISMATCH", mismatch.reasonCode());

        // Consent not found
        PaymentConsentBindingException notFound = assertThrows(PaymentConsentBindingException.class, () ->
                service.initiatePayment(new PaymentInitiationBindingRequest(
                        "c-missing", "idem-nf", "AE070331234567890123456", new BigDecimal("10.00"), "AED", "tpp-1", "c-missing", "ix-nf")));
        assertEquals("CONSENT_NOT_FOUND", notFound.reasonCode());

        // Consent awaiting authorisation
        Consent awaiting = consentService.createConsent("payments", Duration.ofHours(1));
        PaymentConsentBindingException notAuth = assertThrows(PaymentConsentBindingException.class, () ->
                service.initiatePayment(new PaymentInitiationBindingRequest(
                        awaiting.consentId(), "idem-na", "AE070331234567890123456", new BigDecimal("10.00"), "AED", "tpp-1", awaiting.consentId(), "ix-na")));
        assertEquals("CONSENT_NOT_AUTHORISED", notAuth.reasonCode());

        // Revoked consent
        Consent revoked = consentService.createConsent("payments", Duration.ofHours(1));
        consentService.authorizeConsent(revoked.consentId());
        consentService.revokeConsent(revoked.consentId());
        PaymentConsentBindingException revEx = assertThrows(PaymentConsentBindingException.class, () ->
                service.initiatePayment(new PaymentInitiationBindingRequest(
                        revoked.consentId(), "idem-rev", "AE070331234567890123456", new BigDecimal("10.00"), "AED", "tpp-1", revoked.consentId(), "ix-rev")));
        assertEquals("CONSENT_REVOKED", revEx.reasonCode());

        // Wrong scope (accounts instead of payments)
        Consent wrongScope = consentService.createConsent("accounts", Duration.ofHours(1));
        consentService.authorizeConsent(wrongScope.consentId());
        PaymentConsentBindingException scopeEx = assertThrows(PaymentConsentBindingException.class, () ->
                service.initiatePayment(new PaymentInitiationBindingRequest(
                        wrongScope.consentId(), "idem-sc", "AE070331234567890123456", new BigDecimal("10.00"), "AED", "tpp-1", wrongScope.consentId(), "ix-sc")));
        assertEquals("CONSENT_SCOPE_INSUFFICIENT", scopeEx.reasonCode());

        // Expired consent
        Consent expiring = consentService.createConsent("payments", Duration.ofMinutes(5));
        consentService.authorizeConsent(expiring.consentId());
        PaymentInitiationConsentBindingService laterService = new PaymentInitiationConsentBindingService(
                consentRepository, bindingAdapter, auditAdapter, Clock.fixed(BASE_TIME.plus(Duration.ofMinutes(10)), ZoneOffset.UTC));
        PaymentConsentBindingException expEx = assertThrows(PaymentConsentBindingException.class, () ->
                laterService.initiatePayment(new PaymentInitiationBindingRequest(
                        expiring.consentId(), "idem-exp", "AE070331234567890123456", new BigDecimal("10.00"), "AED", "tpp-1", expiring.consentId(), "ix-exp")));
        assertEquals("CONSENT_EXPIRED", expEx.reasonCode());
    }

    @Test
    void handlesConcurrentIdempotentRetriesAndConcurrentSingleUseReplaysAtomically() throws Exception {
        Consent retryConsent = consentService.createConsent("payments", Duration.ofHours(1));
        consentService.authorizeConsent(retryConsent.consentId());

        int threads = 8;
        CountDownLatch startGate = new CountDownLatch(1);
        try (ExecutorService pool = Executors.newFixedThreadPool(threads)) {
            List<Callable<PaymentInitiationReceipt>> retryTasks = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                final String ix = "ix-conc-retry-" + i;
                retryTasks.add(() -> {
                    startGate.await();
                    return service.initiatePayment(new PaymentInitiationBindingRequest(
                            retryConsent.consentId(), "idem-conc-same", "AE070331234567890123456",
                            new BigDecimal("300.00"), "AED", "tpp-pisp-conc", retryConsent.consentId(), ix));
                });
            }
            List<Future<PaymentInitiationReceipt>> futures = new ArrayList<>();
            for (Callable<PaymentInitiationReceipt> task : retryTasks) {
                futures.add(pool.submit(task));
            }
            startGate.countDown();

            List<PaymentInitiationReceipt> receipts = new ArrayList<>();
            for (Future<PaymentInitiationReceipt> f : futures) {
                receipts.add(f.get());
            }
            Set<String> uniquePaymentIds = receipts.stream().map(PaymentInitiationReceipt::paymentId).collect(Collectors.toSet());
            assertEquals(1, uniquePaymentIds.size(), "All concurrent retries must resolve to the exact same paymentId");
            assertEquals(1L, receipts.stream().filter(r -> !r.idempotentReplay()).count());
            assertEquals(threads - 1L, receipts.stream().filter(PaymentInitiationReceipt::idempotentReplay).count());
        }

        // Concurrent replay with DIFFERENT idempotency keys against a single-use consent -> exactly 1 winner, rest fail closed
        Consent singleUseConsent = consentService.createConsent("payments", Duration.ofHours(1));
        consentService.authorizeConsent(singleUseConsent.consentId());
        CountDownLatch replayGate = new CountDownLatch(1);
        try (ExecutorService pool = Executors.newFixedThreadPool(4)) {
            List<Future<String>> outcomes = new ArrayList<>();
            for (int i = 0; i < 4; i++) {
                final String key = "idem-race-" + i;
                final String ix = "ix-race-" + i;
                outcomes.add(pool.submit(() -> {
                    replayGate.await();
                    try {
                        service.initiatePayment(new PaymentInitiationBindingRequest(
                                singleUseConsent.consentId(), key, "AE070331234567890123456",
                                new BigDecimal("75.00"), "AED", "tpp-pisp-race", singleUseConsent.consentId(), ix));
                        return "GRANTED";
                    } catch (PaymentConsentBindingException ex) {
                        return ex.reasonCode();
                    }
                }));
            }
            replayGate.countDown();
            List<String> results = new ArrayList<>();
            for (Future<String> f : outcomes) {
                results.add(f.get());
            }
            assertEquals(1L, results.stream().filter("GRANTED"::equals).count());
            assertEquals(3L, results.stream().filter("CONSENT_ALREADY_CONSUMED"::equals).count());
        }
    }
}
