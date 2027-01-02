package com.xbank.opf.party.infrastructure.bdd;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.xbank.opf.party.application.service.ConsentManagementService;
import com.xbank.opf.party.application.service.PaymentInitiationConsentBindingService;
import com.xbank.opf.party.domain.model.Consent;
import com.xbank.opf.party.domain.model.PaymentBindingFailureCategory;
import com.xbank.opf.party.domain.model.PaymentBindingObservabilitySnapshot;
import com.xbank.opf.party.domain.model.PaymentConsentBindingAuditRecord;
import com.xbank.opf.party.domain.model.PaymentConsentBindingException;
import com.xbank.opf.party.domain.model.PaymentIdempotencyRecord;
import com.xbank.opf.party.domain.model.PaymentInitiationBindingRequest;
import com.xbank.opf.party.domain.model.PaymentInitiationReceipt;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryConsentRepository;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryPaymentConsentBindingAuditAdapter;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryPaymentIdempotencyAdapter;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryPaymentInitiationBindingAdapter;
import com.xbank.opf.party.infrastructure.adapter.out.telemetry.InMemoryPaymentBindingObservabilityAdapter;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;

/**
 * Executable BDD scenario driver for {@code opf/opf_payment_initiation_consent_binding_followup_14.feature} (OPF-151).
 */
final class Opf151PaymentConsentIdempotencyScenarioDriver {

    private static final String VALID_TRACEPARENT = "00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01";

    private InMemoryConsentRepository consentRepository;
    private ConsentManagementService consentService;
    private InMemoryPaymentInitiationBindingAdapter bindingAdapter;
    private InMemoryPaymentConsentBindingAuditAdapter auditAdapter;
    private InMemoryPaymentBindingObservabilityAdapter observabilityAdapter;
    private InMemoryPaymentIdempotencyAdapter idempotencyAdapter;
    private PaymentInitiationConsentBindingService bindingService;
    private Consent activeConsent;

    private PaymentInitiationReceipt firstReceipt;
    private PaymentInitiationReceipt replayedReceipt;
    private PaymentIdempotencyRecord inspectedRecord;

    private PaymentConsentBindingException invalidKeyException;
    private PaymentConsentBindingException payloadConflictException;
    private PaymentConsentBindingException replayConsumedException;

    void prepareHappyScenario() {
        consentRepository = new InMemoryConsentRepository();
        consentService = new ConsentManagementService(consentRepository, 30L);
        bindingAdapter = new InMemoryPaymentInitiationBindingAdapter();
        auditAdapter = new InMemoryPaymentConsentBindingAuditAdapter();
        observabilityAdapter = new InMemoryPaymentBindingObservabilityAdapter();
        idempotencyAdapter = new InMemoryPaymentIdempotencyAdapter(128);
        bindingService = new PaymentInitiationConsentBindingService(
                consentRepository,
                bindingAdapter,
                auditAdapter,
                observabilityAdapter,
                idempotencyAdapter,
                Clock.systemUTC(),
                true,
                50,
                0.25d,
                4,
                true,
                Duration.ofHours(1)
        );
        activeConsent = consentService.authorizeConsent(
                consentService.createConsent("payments", Duration.ofMinutes(30)).consentId());
        firstReceipt = null;
        replayedReceipt = null;
        inspectedRecord = null;
        invalidKeyException = null;
        payloadConflictException = null;
        replayConsumedException = null;
    }

    void processValidDomainRequest() {
        PaymentInitiationBindingRequest initial = new PaymentInitiationBindingRequest(
                activeConsent.consentId(),
                "idem-151-bdd-1",
                "AE070331234567890123456",
                new BigDecimal("125.50"),
                "AED",
                "tpp-bdd-151",
                activeConsent.consentId(),
                "ix-151-bdd-1",
                VALID_TRACEPARENT
        );
        PaymentInitiationBindingRequest retry = new PaymentInitiationBindingRequest(
                activeConsent.consentId(),
                "idem-151-bdd-1",
                "AE070331234567890123456",
                new BigDecimal("125.5"),
                "aed",
                "tpp-bdd-151",
                activeConsent.consentId(),
                "ix-151-bdd-2",
                VALID_TRACEPARENT
        );
        firstReceipt = bindingService.initiatePayment(initial);
        replayedReceipt = bindingService.initiatePayment(retry);
        inspectedRecord = bindingService
                .getIdempotencyRecord(
                        activeConsent.consentId(),
                        "idem-151-bdd-1",
                        "tpp-bdd-151",
                        activeConsent.consentId(),
                        "ix-151-bdd-3",
                        VALID_TRACEPARENT)
                .orElse(null);
    }

    void assertHappyOutcomeAudited() {
        assertNotNull(firstReceipt);
        assertNotNull(replayedReceipt);
        assertFalse(firstReceipt.idempotentReplay());
        assertTrue(replayedReceipt.idempotentReplay());
        assertEquals(firstReceipt.paymentId(), replayedReceipt.paymentId());
        assertEquals("INITIATED", replayedReceipt.status());

        assertNotNull(inspectedRecord);
        assertEquals(1L, inspectedRecord.replayCount());
        assertEquals(firstReceipt.paymentId(), inspectedRecord.paymentId());
        assertEquals(firstReceipt.auditId(), inspectedRecord.originalAuditId());

        assertTrue(bindingService.verifyAuditIntegrity());
        List<PaymentConsentBindingAuditRecord> trail = bindingService.getAuditTrail(activeConsent.consentId());
        assertEquals(2, trail.size());

        PaymentBindingObservabilitySnapshot snapshot = bindingService.getObservabilityDiagnostics();
        assertEquals(PaymentBindingObservabilitySnapshot.HEALTH_HEALTHY, snapshot.healthStatus());
        assertEquals(2L, snapshot.totalRequests());
        assertEquals(1L, snapshot.grantedCount());
        assertEquals(1L, snapshot.idempotentReplayCount());
        assertEquals(0L, snapshot.deniedCount());
    }

    void prepareOutOfPolicyScenario() {
        consentRepository = new InMemoryConsentRepository();
        consentService = new ConsentManagementService(consentRepository, 30L);
        bindingAdapter = new InMemoryPaymentInitiationBindingAdapter();
        auditAdapter = new InMemoryPaymentConsentBindingAuditAdapter();
        observabilityAdapter = new InMemoryPaymentBindingObservabilityAdapter();
        idempotencyAdapter = new InMemoryPaymentIdempotencyAdapter(128);
        bindingService = new PaymentInitiationConsentBindingService(
                consentRepository,
                bindingAdapter,
                auditAdapter,
                observabilityAdapter,
                idempotencyAdapter,
                Clock.systemUTC(),
                true,
                50,
                0.25d,
                4,
                true,
                Duration.ofHours(1)
        );
        activeConsent = consentService.authorizeConsent(
                consentService.createConsent("payments", Duration.ofMinutes(30)).consentId());
        invalidKeyException = null;
        payloadConflictException = null;
        replayConsumedException = null;
    }

    void validateOutOfPolicyRequest() {
        // 1. Malformed idempotency key fails closed without corrupting consent
        try {
            bindingService.initiatePayment(new PaymentInitiationBindingRequest(
                    activeConsent.consentId(),
                    "bad key with spaces",
                    "AE070331234567890123456",
                    new BigDecimal("80.00"),
                    "AED",
                    "tpp-bdd-151",
                    activeConsent.consentId(),
                    "ix-151-neg-1",
                    VALID_TRACEPARENT
            ));
        } catch (PaymentConsentBindingException ex) {
            invalidKeyException = ex;
        }

        // 2. Commit valid payment, then tamper amount under same key -> 409 IDEMPOTENCY_PAYLOAD_CONFLICT
        bindingService.initiatePayment(new PaymentInitiationBindingRequest(
                activeConsent.consentId(),
                "idem-151-neg-commit",
                "AE070331234567890123456",
                new BigDecimal("80.00"),
                "AED",
                "tpp-bdd-151",
                activeConsent.consentId(),
                "ix-151-neg-2",
                VALID_TRACEPARENT
        ));
        try {
            bindingService.initiatePayment(new PaymentInitiationBindingRequest(
                    activeConsent.consentId(),
                    "idem-151-neg-commit",
                    "AE070331234567890123456",
                    new BigDecimal("99.00"),
                    "AED",
                    "tpp-bdd-151",
                    activeConsent.consentId(),
                    "ix-151-neg-3",
                    VALID_TRACEPARENT
            ));
        } catch (PaymentConsentBindingException ex) {
            payloadConflictException = ex;
        }

        // 3. Replay consumed single-use consent with a new key -> 403 CONSENT_ALREADY_CONSUMED
        try {
            bindingService.initiatePayment(new PaymentInitiationBindingRequest(
                    activeConsent.consentId(),
                    "idem-151-neg-replay",
                    "AE070331234567890123456",
                    new BigDecimal("80.00"),
                    "AED",
                    "tpp-bdd-151",
                    activeConsent.consentId(),
                    "ix-151-neg-4",
                    VALID_TRACEPARENT
            ));
        } catch (PaymentConsentBindingException ex) {
            replayConsumedException = ex;
        }
    }

    void assertDeniedFailClosedWithZeroCorruption() {
        assertNotNull(invalidKeyException);
        assertEquals("INVALID_IDEMPOTENCY_KEY", invalidKeyException.reasonCode());
        assertFalse(invalidKeyException.isConflict());
        assertEquals(PaymentBindingFailureCategory.VALIDATION_FAILURE, invalidKeyException.failureCategory());

        assertNotNull(payloadConflictException);
        assertEquals("IDEMPOTENCY_PAYLOAD_CONFLICT", payloadConflictException.reasonCode());
        assertTrue(payloadConflictException.isConflict());
        assertEquals(PaymentBindingFailureCategory.IDEMPOTENCY_CONFLICT, payloadConflictException.failureCategory());
        assertFalse(payloadConflictException.retryable());

        assertNotNull(replayConsumedException);
        assertEquals("CONSENT_ALREADY_CONSUMED", replayConsumedException.reasonCode());
        assertFalse(replayConsumedException.isConflict());
        assertEquals(PaymentBindingFailureCategory.REPLAY_VIOLATION, replayConsumedException.failureCategory());

        PaymentIdempotencyRecord retained = idempotencyAdapter
                .find("tpp-bdd-151", "idem-151-neg-commit", Instant.now())
                .orElseThrow();
        assertEquals(new BigDecimal("80.00"), retained.amount());
        assertTrue(idempotencyAdapter.find("tpp-bdd-151", "idem-151-neg-replay", Instant.now()).isEmpty());
        assertTrue(bindingService.verifyAuditIntegrity());
    }
}
