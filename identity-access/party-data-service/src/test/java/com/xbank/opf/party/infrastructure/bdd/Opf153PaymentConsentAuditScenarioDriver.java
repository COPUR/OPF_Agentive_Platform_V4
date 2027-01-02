package com.xbank.opf.party.infrastructure.bdd;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.xbank.opf.party.application.service.ConsentManagementService;
import com.xbank.opf.party.application.service.PaymentInitiationConsentBindingService;
import com.xbank.opf.party.domain.model.Consent;
import com.xbank.opf.party.domain.model.PaymentBindingAuditPage;
import com.xbank.opf.party.domain.model.PaymentBindingAuditQuery;
import com.xbank.opf.party.domain.model.PaymentBindingAuditVerificationReport;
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

/**
 * Executable BDD scenario driver for {@code opf/opf_payment_initiation_consent_binding_followup_16.feature} (OPF-153).
 */
final class Opf153PaymentConsentAuditScenarioDriver {

    private static final String VALID_TRACEPARENT = "00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01";

    private InMemoryConsentRepository consentRepository;
    private ConsentManagementService consentService;
    private InMemoryPaymentInitiationBindingAdapter bindingAdapter;
    private InMemoryPaymentConsentBindingAuditAdapter auditAdapter;
    private PaymentInitiationConsentBindingService bindingService;
    private Consent activeConsent;

    private PaymentInitiationReceipt firstReceipt;
    private PaymentInitiationReceipt replayedReceipt;
    private PaymentBindingAuditPage auditPage;
    private PaymentBindingAuditVerificationReport verificationReport;

    private PaymentConsentBindingException replayException;
    private PaymentConsentBindingException mismatchException;

    void prepareHappyScenario() {
        consentRepository = new InMemoryConsentRepository();
        consentService = new ConsentManagementService(consentRepository, 30L);
        bindingAdapter = new InMemoryPaymentInitiationBindingAdapter();
        auditAdapter = new InMemoryPaymentConsentBindingAuditAdapter(128);
        bindingService = new PaymentInitiationConsentBindingService(
                consentRepository,
                bindingAdapter,
                auditAdapter,
                new InMemoryPaymentBindingObservabilityAdapter(),
                Clock.systemUTC(),
                true,
                50,
                0.25d,
                4,
                true,
                50
        );
        activeConsent = consentService.authorizeConsent(
                consentService.createConsent("payments", Duration.ofMinutes(30)).consentId());
        firstReceipt = null;
        replayedReceipt = null;
        auditPage = null;
        verificationReport = null;
    }

    void processValidDomainRequest() {
        firstReceipt = bindingService.initiatePayment(new PaymentInitiationBindingRequest(
                activeConsent.consentId(),
                "idem-153-bdd-1",
                "AE070331234567890123456",
                new BigDecimal("180.00"),
                "AED",
                "tpp-bdd-153",
                activeConsent.consentId(),
                "ix-153-bdd-1",
                VALID_TRACEPARENT
        ));
        replayedReceipt = bindingService.initiatePayment(new PaymentInitiationBindingRequest(
                activeConsent.consentId(),
                "idem-153-bdd-1",
                "AE070331234567890123456",
                new BigDecimal("180.00"),
                "AED",
                "tpp-bdd-153",
                activeConsent.consentId(),
                "ix-153-bdd-2",
                VALID_TRACEPARENT
        ));
        auditPage = bindingService.queryAuditTrail(
                new PaymentBindingAuditQuery(activeConsent.consentId(), null, "idem-153-bdd-1", null, null, 10),
                VALID_TRACEPARENT
        );
        verificationReport = bindingService.verifyAuditTrail(activeConsent.consentId(), VALID_TRACEPARENT);
    }

    void assertHappyOutcomeAudited() {
        assertNotNull(firstReceipt);
        assertNotNull(replayedReceipt);
        assertFalse(firstReceipt.idempotentReplay());
        assertTrue(replayedReceipt.idempotentReplay());
        assertEquals(firstReceipt.paymentId(), replayedReceipt.paymentId());

        assertNotNull(auditPage);
        assertTrue(auditPage.chainVerified());
        assertEquals(2, auditPage.entries().size());
        assertEquals(2, auditPage.totalMatching());
        assertFalse(auditPage.truncated());
        assertEquals(replayedReceipt.auditHash(), auditPage.headHash());

        assertNotNull(verificationReport);
        assertTrue(verificationReport.chainVerified());
        assertEquals(2L, verificationReport.totalEntriesVerified());
        assertEquals(2L, verificationReport.consentEntryCount());
        assertEquals(1L, verificationReport.grantedCount());
        assertEquals(1L, verificationReport.idempotentReplayCount());
        assertEquals(0L, verificationReport.deniedCount());
        assertNull(verificationReport.firstBrokenSequence());
        assertEquals("", verificationReport.failureDetail());
    }

    void prepareOutOfPolicyScenario() {
        consentRepository = new InMemoryConsentRepository();
        consentService = new ConsentManagementService(consentRepository, 30L);
        bindingAdapter = new InMemoryPaymentInitiationBindingAdapter();
        auditAdapter = new InMemoryPaymentConsentBindingAuditAdapter(128);
        bindingService = new PaymentInitiationConsentBindingService(
                consentRepository,
                bindingAdapter,
                auditAdapter,
                new InMemoryPaymentBindingObservabilityAdapter(),
                Clock.systemUTC(),
                true,
                50,
                0.25d,
                4,
                true,
                50
        );
        activeConsent = consentService.authorizeConsent(
                consentService.createConsent("payments", Duration.ofMinutes(30)).consentId());
        replayException = null;
        mismatchException = null;
    }

    void validateOutOfPolicyRequest() {
        bindingService.initiatePayment(new PaymentInitiationBindingRequest(
                activeConsent.consentId(),
                "idem-153-neg-1",
                "AE070331234567890123456",
                new BigDecimal("95.00"),
                "AED",
                "tpp-bdd-153",
                activeConsent.consentId(),
                "ix-153-neg-1",
                VALID_TRACEPARENT
        ));
        try {
            bindingService.initiatePayment(new PaymentInitiationBindingRequest(
                    activeConsent.consentId(),
                    "idem-153-neg-2",
                    "AE070331234567890123456",
                    new BigDecimal("95.00"),
                    "AED",
                    "tpp-bdd-153",
                    activeConsent.consentId(),
                    "ix-153-neg-2",
                    VALID_TRACEPARENT
            ));
        } catch (PaymentConsentBindingException ex) {
            replayException = ex;
        }
        try {
            bindingService.initiatePayment(new PaymentInitiationBindingRequest(
                    activeConsent.consentId(),
                    "idem-153-neg-3",
                    "AE070331234567890123456",
                    new BigDecimal("95.00"),
                    "AED",
                    "tpp-bdd-153",
                    "c-other-consent",
                    "ix-153-neg-3",
                    VALID_TRACEPARENT
            ));
        } catch (PaymentConsentBindingException ex) {
            mismatchException = ex;
        }
    }

    void assertDeniedFailClosedWithZeroCorruption() {
        assertNotNull(replayException);
        assertEquals("CONSENT_ALREADY_CONSUMED", replayException.reasonCode());
        assertNotNull(mismatchException);
        assertEquals("CONSENT_TOKEN_MISMATCH", mismatchException.reasonCode());

        PaymentBindingAuditPage deniedPage = bindingService.queryAuditTrail(
                new PaymentBindingAuditQuery(
                        activeConsent.consentId(),
                        PaymentConsentBindingAuditRecord.Outcome.DENIED,
                        null,
                        null,
                        null,
                        10),
                VALID_TRACEPARENT
        );
        assertTrue(deniedPage.chainVerified());
        assertEquals(2, deniedPage.entries().size());
        assertTrue(deniedPage.entries().stream().allMatch(PaymentConsentBindingAuditRecord::isStatePreserved));

        PaymentBindingAuditVerificationReport report =
                bindingService.verifyAuditTrail(activeConsent.consentId(), VALID_TRACEPARENT);
        assertTrue(report.chainVerified());
        assertEquals(1L, report.grantedCount());
        assertEquals(2L, report.deniedCount());
    }
}
