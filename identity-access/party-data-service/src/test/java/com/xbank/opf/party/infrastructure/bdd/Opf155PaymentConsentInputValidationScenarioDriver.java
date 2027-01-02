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
import com.xbank.opf.party.domain.model.PaymentInitiationBindingRequest;
import com.xbank.opf.party.domain.model.PaymentInitiationReceipt;
import com.xbank.opf.party.domain.model.PaymentInputValidationPolicy;
import com.xbank.opf.party.domain.model.PaymentInputValidationReport;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryConsentRepository;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryPaymentConsentBindingAuditAdapter;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryPaymentInitiationBindingAdapter;
import com.xbank.opf.party.infrastructure.adapter.out.telemetry.InMemoryPaymentBindingObservabilityAdapter;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.util.List;

/**
 * Executable BDD scenario driver for {@code opf/opf_payment_initiation_consent_binding_followup_18.feature} (OPF-155).
 */
final class Opf155PaymentConsentInputValidationScenarioDriver {

    private static final String VALID_TRACEPARENT = "00-7cf92f3577b34da6a3ce929d0e0e4799-00f067aa0ba902c8-01";
    private static final String VALID_IBAN = "AE070331234567890123456";

    private InMemoryConsentRepository consentRepository;
    private ConsentManagementService consentService;
    private InMemoryPaymentInitiationBindingAdapter bindingAdapter;
    private InMemoryPaymentConsentBindingAuditAdapter auditAdapter;
    private InMemoryPaymentBindingObservabilityAdapter observabilityAdapter;
    private PaymentInitiationConsentBindingService bindingService;
    private Consent activeConsent;

    private PaymentInputValidationReport validPreflightReport;
    private PaymentInitiationReceipt boundReceipt;
    private PaymentInitiationReceipt replayedReceipt;

    private PaymentConsentBindingException malformedIbanException;
    private PaymentConsentBindingException mismatchedConsentException;
    private PaymentConsentBindingException replayConsumedException;

    void prepareHappyScenario() {
        consentRepository = new InMemoryConsentRepository();
        consentService = new ConsentManagementService(consentRepository, 30L);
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
                4,
                PaymentInputValidationPolicy.defaults()
        );
        activeConsent = consentService.authorizeConsent(
                consentService.createConsent("payments", Duration.ofMinutes(30)).consentId());
        validPreflightReport = null;
        boundReceipt = null;
        replayedReceipt = null;
        malformedIbanException = null;
        mismatchedConsentException = null;
        replayConsumedException = null;
    }

    void processValidDomainRequest() {
        PaymentInitiationBindingRequest req = new PaymentInitiationBindingRequest(
                activeConsent.consentId(),
                "idem-155-ok-1",
                VALID_IBAN,
                new BigDecimal("425.50"),
                "aed",
                "tpp-pisp-155",
                activeConsent.consentId(),
                "ix-155-happy-1",
                VALID_TRACEPARENT
        );
        validPreflightReport = bindingService.validatePaymentInput(req);
        boundReceipt = bindingService.initiatePayment(req);
        replayedReceipt = bindingService.initiatePayment(new PaymentInitiationBindingRequest(
                activeConsent.consentId(),
                "idem-155-ok-1",
                VALID_IBAN,
                new BigDecimal("425.5"),
                "AED",
                "tpp-pisp-155",
                activeConsent.consentId(),
                "ix-155-happy-2",
                VALID_TRACEPARENT
        ));
    }

    void assertHappyOutcomeAudited() {
        assertNotNull(validPreflightReport);
        assertTrue(validPreflightReport.valid());
        assertEquals("PAYMENT_INPUT_VALID", validPreflightReport.primaryReasonCode());
        assertEquals("AED", validPreflightReport.normalizedCurrency());
        assertEquals("AE07****3456", validPreflightReport.maskedCreditorAccount());
        assertEquals(0, validPreflightReport.violationCount());

        assertNotNull(boundReceipt);
        assertNotNull(replayedReceipt);
        assertFalse(boundReceipt.idempotentReplay());
        assertTrue(replayedReceipt.idempotentReplay());
        assertEquals(boundReceipt.paymentId(), replayedReceipt.paymentId());

        assertTrue(bindingService.verifyAuditIntegrity());
        List<PaymentConsentBindingAuditRecord> trail = bindingService.getAuditTrail(activeConsent.consentId());
        assertEquals(3, trail.size());

        PaymentBindingObservabilitySnapshot snapshot = bindingService.getObservabilityDiagnostics();
        assertEquals(PaymentBindingObservabilitySnapshot.HEALTH_HEALTHY, snapshot.healthStatus());
        assertEquals(3L, snapshot.totalRequests());
        assertEquals(0L, snapshot.deniedCount());
    }

    void prepareOutOfPolicyScenario() {
        prepareHappyScenario();
        boundReceipt = bindingService.initiatePayment(new PaymentInitiationBindingRequest(
                activeConsent.consentId(),
                "idem-155-orig",
                VALID_IBAN,
                new BigDecimal("150.00"),
                "AED",
                "tpp-pisp-155",
                activeConsent.consentId(),
                "ix-155-orig",
                VALID_TRACEPARENT
        ));
    }

    void validateOutOfPolicyRequest() {
        // 1. Malformed IBAN fails closed with INVALID_CREDITOR_ACCOUNT
        try {
            bindingService.initiatePayment(new PaymentInitiationBindingRequest(
                    activeConsent.consentId(),
                    "idem-155-bad-iban",
                    "AE980331234567890123456",
                    new BigDecimal("150.00"),
                    "AED",
                    "tpp-pisp-155",
                    activeConsent.consentId(),
                    "ix-155-bad-iban",
                    VALID_TRACEPARENT
            ));
        } catch (PaymentConsentBindingException ex) {
            malformedIbanException = ex;
        }

        // 2. Mismatched token consent_id fails closed with CONSENT_TOKEN_MISMATCH
        try {
            bindingService.initiatePayment(new PaymentInitiationBindingRequest(
                    activeConsent.consentId(),
                    "idem-155-mis",
                    VALID_IBAN,
                    new BigDecimal("150.00"),
                    "AED",
                    "tpp-pisp-155",
                    "consent-other-155",
                    "ix-155-mis",
                    VALID_TRACEPARENT
            ));
        } catch (PaymentConsentBindingException ex) {
            mismatchedConsentException = ex;
        }

        // 3. Replayed consumed single-use consent with new key fails closed with CONSENT_ALREADY_CONSUMED
        try {
            bindingService.initiatePayment(new PaymentInitiationBindingRequest(
                    activeConsent.consentId(),
                    "idem-155-replay",
                    VALID_IBAN,
                    new BigDecimal("150.00"),
                    "AED",
                    "tpp-pisp-155",
                    activeConsent.consentId(),
                    "ix-155-replay",
                    VALID_TRACEPARENT
            ));
        } catch (PaymentConsentBindingException ex) {
            replayConsumedException = ex;
        }
    }

    void assertDeniedFailClosedWithZeroCorruption() {
        assertNotNull(malformedIbanException);
        assertEquals("INVALID_CREDITOR_ACCOUNT", malformedIbanException.reasonCode());
        assertEquals(PaymentBindingFailureCategory.VALIDATION_FAILURE, malformedIbanException.failureCategory());

        assertNotNull(mismatchedConsentException);
        assertEquals("CONSENT_TOKEN_MISMATCH", mismatchedConsentException.reasonCode());
        assertEquals(PaymentBindingFailureCategory.AUTH_FAILURE, mismatchedConsentException.failureCategory());

        assertNotNull(replayConsumedException);
        assertEquals("CONSENT_ALREADY_CONSUMED", replayConsumedException.reasonCode());
        assertEquals(PaymentBindingFailureCategory.REPLAY_VIOLATION, replayConsumedException.failureCategory());

        assertEquals(boundReceipt.paymentId(), bindingAdapter.findByConsentId(activeConsent.consentId()).orElseThrow().paymentId());
        assertTrue(bindingService.verifyAuditIntegrity());
        assertEquals(4, bindingService.getAuditTrail(activeConsent.consentId()).size());
    }
}
