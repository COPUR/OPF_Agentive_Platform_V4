package com.xbank.opf.party.infrastructure.bdd;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.xbank.opf.party.application.service.ConsentManagementService;
import com.xbank.opf.party.application.service.PaymentInitiationConsentBindingService;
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
import java.util.List;

/**
 * Executable BDD scenario driver for {@code opf/opf_payment_initiation_consent_binding_followup_6.feature} (OPF-138).
 */
final class Opf138PaymentInputValidationScenarioDriver {

    private InMemoryConsentRepository consentRepository;
    private ConsentManagementService consentService;
    private InMemoryPaymentInitiationBindingAdapter bindingAdapter;
    private InMemoryPaymentConsentBindingAuditAdapter auditAdapter;
    private PaymentInitiationConsentBindingService bindingService;
    private Consent activeConsent;
    private PaymentInitiationReceipt receipt;
    private PaymentConsentBindingException deniedException;

    void prepareHappyScenario() {
        consentRepository = new InMemoryConsentRepository();
        consentService = new ConsentManagementService(consentRepository, 60L);
        bindingAdapter = new InMemoryPaymentInitiationBindingAdapter();
        auditAdapter = new InMemoryPaymentConsentBindingAuditAdapter();
        bindingService = new PaymentInitiationConsentBindingService(
                consentRepository,
                bindingAdapter,
                auditAdapter,
                Clock.systemUTC()
        );
        activeConsent = consentService.createConsent("payments", Duration.ofMinutes(30));
        consentService.authorizeConsent(activeConsent.consentId());
        receipt = null;
        deniedException = null;
    }

    void processValidDomainRequest() {
        receipt = bindingService.initiatePayment(new PaymentInitiationBindingRequest(
                activeConsent.consentId(),
                "idem-bdd-138-valid-01",
                "  ae070331234567890123456  ",
                new BigDecimal("425.50"),
                "aed",
                "tpp-bdd-pisp-138",
                activeConsent.consentId(),
                "corr-bdd-138-happy-01"
        ));
    }

    void assertHappyOutcomeAudited() {
        assertNotNull(receipt);
        assertEquals("INITIATED", receipt.status());
        assertFalse(receipt.idempotentReplay());
        assertEquals("AE070331234567890123456", receipt.creditorAccount());
        assertEquals("AED", receipt.currency());
        List<PaymentConsentBindingAuditRecord> audits = auditAdapter.findByConsentId(activeConsent.consentId());
        assertEquals(1, audits.size());
        assertEquals(PaymentConsentBindingAuditRecord.Outcome.GRANTED, audits.get(0).outcome());
        assertEquals("PAYMENT_CONSENT_BOUND", audits.get(0).reasonCode());
    }

    void prepareOutOfPolicyScenario() {
        prepareHappyScenario();
    }

    void validateOutOfPolicyRequest() {
        try {
            bindingService.initiatePayment(new PaymentInitiationBindingRequest(
                    activeConsent.consentId(),
                    "idem-bdd-138-invalid-iban",
                    "NOT-A-VALID-IBAN!!",
                    new BigDecimal("100.00"),
                    "AED",
                    "tpp-bdd-pisp-138",
                    activeConsent.consentId(),
                    "corr-bdd-138-negative-01"
            ));
        } catch (PaymentConsentBindingException ex) {
            deniedException = ex;
        }
    }

    void assertDeniedFailClosedWithZeroCorruption() {
        assertNotNull(deniedException, "Malformed creditor IBAN must fail closed");
        assertEquals("INVALID_CREDITOR_ACCOUNT", deniedException.reasonCode());
        assertFalse(deniedException.isConflict());
        assertNotNull(deniedException.auditId());
        assertTrue(bindingAdapter.findByConsentId(activeConsent.consentId()).isEmpty(),
                "Consent must remain unconsumed after input validation rejection");
        assertEquals(ConsentStatus.AUTHORISED,
                consentRepository.findById(activeConsent.consentId()).orElseThrow().status());
        List<PaymentConsentBindingAuditRecord> audits = auditAdapter.findByConsentId(activeConsent.consentId());
        assertEquals(1, audits.size());
        assertEquals(PaymentConsentBindingAuditRecord.Outcome.DENIED, audits.get(0).outcome());
        assertEquals("INVALID_CREDITOR_ACCOUNT", audits.get(0).reasonCode());
    }
}
