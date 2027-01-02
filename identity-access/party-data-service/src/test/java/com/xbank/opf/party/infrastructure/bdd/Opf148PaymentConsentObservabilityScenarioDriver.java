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
import com.xbank.opf.party.domain.model.PaymentBindingTelemetryEvent;
import com.xbank.opf.party.domain.model.PaymentConsentBindingAuditRecord;
import com.xbank.opf.party.domain.model.PaymentConsentBindingException;
import com.xbank.opf.party.domain.model.PaymentInitiationBindingRequest;
import com.xbank.opf.party.domain.model.PaymentInitiationReceipt;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryConsentRepository;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryPaymentConsentBindingAuditAdapter;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryPaymentInitiationBindingAdapter;
import com.xbank.opf.party.infrastructure.adapter.out.telemetry.InMemoryPaymentBindingObservabilityAdapter;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.util.List;

/**
 * Executable BDD scenario driver for {@code opf/opf_payment_initiation_consent_binding_followup_12.feature} (OPF-148).
 */
final class Opf148PaymentConsentObservabilityScenarioDriver {

    private static final String VALID_TRACEPARENT = "00-7cf92f3577b34da6a3ce929d0e0e4799-00f067aa0ba902c8-01";
    private static final String EXPECTED_TRACE_ID = "7cf92f3577b34da6a3ce929d0e0e4799";

    private InMemoryConsentRepository consentRepository;
    private ConsentManagementService consentService;
    private InMemoryPaymentInitiationBindingAdapter bindingAdapter;
    private InMemoryPaymentConsentBindingAuditAdapter auditAdapter;
    private InMemoryPaymentBindingObservabilityAdapter observabilityAdapter;
    private PaymentInitiationConsentBindingService bindingService;
    private Consent activeConsent;
    private PaymentInitiationReceipt initialReceipt;
    private PaymentInitiationReceipt replayedReceipt;
    private PaymentConsentBindingException replayDeniedException;
    private PaymentConsentBindingException mismatchDeniedException;

    void prepareHappyScenario() {
        consentRepository = new InMemoryConsentRepository();
        consentService = new ConsentManagementService(consentRepository, 60L);
        bindingAdapter = new InMemoryPaymentInitiationBindingAdapter();
        auditAdapter = new InMemoryPaymentConsentBindingAuditAdapter();
        observabilityAdapter = new InMemoryPaymentBindingObservabilityAdapter();
        bindingService = new PaymentInitiationConsentBindingService(
                consentRepository,
                bindingAdapter,
                auditAdapter,
                observabilityAdapter,
                Clock.systemUTC(),
                true,
                50,
                0.25d,
                4
        );
        Consent created = consentService.createConsent("payments", Duration.ofMinutes(30));
        activeConsent = consentService.authorizeConsent(created.consentId());
        initialReceipt = null;
        replayedReceipt = null;
        replayDeniedException = null;
        mismatchDeniedException = null;
    }

    void processValidDomainRequest() {
        initialReceipt = bindingService.initiatePayment(new PaymentInitiationBindingRequest(
                activeConsent.consentId(),
                "idem-bdd-148-happy",
                "AE070331234567890123456",
                new BigDecimal("350.00"),
                "AED",
                "tpp-bdd-148",
                activeConsent.consentId(),
                "ix-bdd-148-initial",
                VALID_TRACEPARENT
        ));
        replayedReceipt = bindingService.initiatePayment(new PaymentInitiationBindingRequest(
                activeConsent.consentId(),
                "idem-bdd-148-happy",
                "AE070331234567890123456",
                new BigDecimal("350.0"),
                "aed",
                "tpp-bdd-148",
                activeConsent.consentId(),
                "ix-bdd-148-retry",
                VALID_TRACEPARENT
        ));
    }

    void assertHappyOutcomeAudited() {
        assertNotNull(initialReceipt);
        assertNotNull(replayedReceipt);
        assertEquals(initialReceipt.paymentId(), replayedReceipt.paymentId());
        assertFalse(initialReceipt.idempotentReplay());
        assertTrue(replayedReceipt.idempotentReplay());
        assertTrue(bindingService.verifyAuditIntegrity());

        PaymentBindingObservabilitySnapshot snapshot = bindingService.getObservabilityDiagnostics();
        assertEquals(PaymentBindingObservabilitySnapshot.HEALTH_HEALTHY, snapshot.healthStatus());
        assertTrue(snapshot.auditChainVerified());
        assertEquals(2L, snapshot.totalRequests());
        assertEquals(1L, snapshot.grantedCount());
        assertEquals(1L, snapshot.idempotentReplayCount());
        assertEquals(0L, snapshot.deniedCount());
        assertEquals(0L, snapshot.replayViolationCount());
        assertEquals(0L, snapshot.conflictCount());
        assertEquals(1L, snapshot.reasonCodeCounts().get("PAYMENT_CONSENT_BOUND"));
        assertEquals(1L, snapshot.reasonCodeCounts().get("IDEMPOTENT_REPLAY_RETURNED"));
        assertTrue(snapshot.recentFailures().isEmpty());
    }

    void prepareOutOfPolicyScenario() {
        consentRepository = new InMemoryConsentRepository();
        consentService = new ConsentManagementService(consentRepository, 60L);
        bindingAdapter = new InMemoryPaymentInitiationBindingAdapter();
        auditAdapter = new InMemoryPaymentConsentBindingAuditAdapter();
        observabilityAdapter = new InMemoryPaymentBindingObservabilityAdapter();
        bindingService = new PaymentInitiationConsentBindingService(
                consentRepository,
                bindingAdapter,
                auditAdapter,
                observabilityAdapter,
                Clock.systemUTC(),
                true,
                50,
                0.25d,
                4
        );
        Consent created = consentService.createConsent("payments", Duration.ofMinutes(30));
        activeConsent = consentService.authorizeConsent(created.consentId());
        initialReceipt = bindingService.initiatePayment(new PaymentInitiationBindingRequest(
                activeConsent.consentId(),
                "idem-bdd-148-orig",
                "AE070331234567890123456",
                new BigDecimal("190.00"),
                "AED",
                "tpp-bdd-148",
                activeConsent.consentId(),
                "ix-bdd-148-orig",
                VALID_TRACEPARENT
        ));
        replayDeniedException = null;
        mismatchDeniedException = null;
    }

    void validateOutOfPolicyRequest() {
        try {
            bindingService.initiatePayment(new PaymentInitiationBindingRequest(
                    activeConsent.consentId(),
                    "idem-bdd-148-replay",
                    "AE070331234567890123456",
                    new BigDecimal("190.00"),
                    "AED",
                    "tpp-bdd-148",
                    activeConsent.consentId(),
                    "ix-bdd-148-replay",
                    VALID_TRACEPARENT
            ));
        } catch (PaymentConsentBindingException ex) {
            replayDeniedException = ex;
        }

        try {
            bindingService.initiatePayment(new PaymentInitiationBindingRequest(
                    activeConsent.consentId(),
                    "idem-bdd-148-mismatch",
                    "AE070331234567890123456",
                    new BigDecimal("190.00"),
                    "AED",
                    "tpp-bdd-148",
                    "consent-other-mismatch",
                    "ix-bdd-148-mismatch",
                    VALID_TRACEPARENT
            ));
        } catch (PaymentConsentBindingException ex) {
            mismatchDeniedException = ex;
        }
    }

    void assertDeniedFailClosedWithZeroCorruption() {
        assertNotNull(replayDeniedException, "Replayed single-use payment consent must fail closed");
        assertEquals("CONSENT_ALREADY_CONSUMED", replayDeniedException.reasonCode());
        assertEquals(PaymentBindingFailureCategory.REPLAY_VIOLATION, replayDeniedException.failureCategory());
        assertFalse(replayDeniedException.retryable());
        assertEquals(EXPECTED_TRACE_ID, replayDeniedException.traceId());

        assertNotNull(mismatchDeniedException, "Mismatched token consent_id must fail closed");
        assertEquals("CONSENT_TOKEN_MISMATCH", mismatchDeniedException.reasonCode());
        assertEquals(PaymentBindingFailureCategory.AUTH_FAILURE, mismatchDeniedException.failureCategory());
        assertFalse(mismatchDeniedException.retryable());
        assertEquals(EXPECTED_TRACE_ID, mismatchDeniedException.traceId());

        assertEquals(
                initialReceipt.paymentId(),
                bindingAdapter.findByConsentId(activeConsent.consentId()).orElseThrow().paymentId()
        );
        assertTrue(bindingService.verifyAuditIntegrity());

        List<PaymentConsentBindingAuditRecord> trail = bindingService.getAuditTrail(activeConsent.consentId());
        assertEquals(3, trail.size());
        assertEquals(PaymentConsentBindingAuditRecord.Outcome.GRANTED, trail.get(0).outcome());
        assertEquals(PaymentConsentBindingAuditRecord.Outcome.DENIED, trail.get(1).outcome());
        assertEquals(PaymentConsentBindingAuditRecord.Outcome.DENIED, trail.get(2).outcome());

        List<PaymentBindingTelemetryEvent> failures = bindingService.getRecentFailures(activeConsent.consentId(), 10);
        assertEquals(2, failures.size());
        assertEquals("CONSENT_ALREADY_CONSUMED", failures.get(0).reasonCode());
        assertEquals("CONSENT_TOKEN_MISMATCH", failures.get(1).reasonCode());
    }
}
