package com.xbank.opf.party.infrastructure.bdd;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.xbank.opf.party.application.service.ConsentManagementService;
import com.xbank.opf.party.application.service.PaymentInitiationConsentBindingService;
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
import java.util.List;

/**
 * Executable BDD scenario driver for {@code opf/opf_payment_initiation_consent_binding_followup_4.feature} (OPF-136).
 */
final class Opf136PaymentConsentAuditScenarioDriver {

    private InMemoryConsentRepository consentRepository;
    private ConsentManagementService consentService;
    private InMemoryPaymentInitiationBindingAdapter bindingAdapter;
    private InMemoryPaymentConsentBindingAuditAdapter auditAdapter;
    private PaymentInitiationConsentBindingService bindingService;
    private Consent activeConsent;
    private PaymentInitiationReceipt initialReceipt;
    private PaymentInitiationReceipt replayedReceipt;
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
        initialReceipt = null;
        replayedReceipt = null;
        deniedException = null;
    }

    void processValidDomainRequest() {
        initialReceipt = bindingService.initiatePayment(new PaymentInitiationBindingRequest(
                activeConsent.consentId(),
                "idem-bdd-136-happy",
                "AE070331234567890123456",
                new BigDecimal("420.00"),
                "AED",
                "tpp-bdd-136",
                activeConsent.consentId(),
                "corr-bdd-136-initial"
        ));
        replayedReceipt = bindingService.initiatePayment(new PaymentInitiationBindingRequest(
                activeConsent.consentId(),
                "idem-bdd-136-happy",
                "AE070331234567890123456",
                new BigDecimal("420.0"),
                "aed",
                "tpp-bdd-136",
                activeConsent.consentId(),
                "corr-bdd-136-retry"
        ));
    }

    void assertHappyOutcomeAudited() {
        assertNotNull(initialReceipt);
        assertNotNull(replayedReceipt);
        assertEquals(initialReceipt.paymentId(), replayedReceipt.paymentId());
        assertEquals(1L, initialReceipt.auditSequence());
        assertEquals(2L, replayedReceipt.auditSequence());
        assertEquals(64, initialReceipt.auditHash().length());
        assertEquals(64, replayedReceipt.auditHash().length());
        assertNotEquals(initialReceipt.auditHash(), replayedReceipt.auditHash());
        assertTrue(bindingService.verifyAuditIntegrity());

        List<PaymentConsentBindingAuditRecord> trail = bindingService.getAuditTrail(activeConsent.consentId());
        assertEquals(2, trail.size());

        PaymentConsentBindingAuditRecord first = trail.get(0);
        assertEquals(1L, first.sequence());
        assertEquals(PaymentConsentBindingAuditRecord.GENESIS_HASH, first.previousHash());
        assertEquals(initialReceipt.auditHash(), first.entryHash());
        assertEquals(PaymentConsentBindingAuditRecord.Outcome.GRANTED, first.outcome());
        assertEquals("AUTHORISED", first.fromState());
        assertEquals("CONSUMED", first.toState());
        assertEquals(initialReceipt.paymentId(), first.paymentId());

        PaymentConsentBindingAuditRecord second = trail.get(1);
        assertEquals(2L, second.sequence());
        assertEquals(first.entryHash(), second.previousHash());
        assertEquals(replayedReceipt.auditHash(), second.entryHash());
        assertEquals(PaymentConsentBindingAuditRecord.Outcome.IDEMPOTENT_REPLAY, second.outcome());
        assertEquals("CONSUMED", second.fromState());
        assertEquals("CONSUMED", second.toState());
        assertTrue(second.isStatePreserved());
    }

    void prepareOutOfPolicyScenario() {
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
        initialReceipt = bindingService.initiatePayment(new PaymentInitiationBindingRequest(
                activeConsent.consentId(),
                "idem-bdd-136-orig",
                "AE070331234567890123456",
                new BigDecimal("180.00"),
                "AED",
                "tpp-bdd-136",
                activeConsent.consentId(),
                "corr-bdd-136-orig"
        ));
        deniedException = null;
    }

    void validateOutOfPolicyRequest() {
        try {
            bindingService.initiatePayment(new PaymentInitiationBindingRequest(
                    activeConsent.consentId(),
                    "idem-bdd-136-replay",
                    "AE070331234567890123456",
                    new BigDecimal("180.00"),
                    "AED",
                    "tpp-bdd-136",
                    activeConsent.consentId(),
                    "corr-bdd-136-replay"
            ));
        } catch (PaymentConsentBindingException ex) {
            deniedException = ex;
        }
    }

    void assertDeniedFailClosedWithZeroCorruption() {
        assertNotNull(deniedException, "Replayed single-use payment consent must fail closed");
        assertEquals("CONSENT_ALREADY_CONSUMED", deniedException.reasonCode());
        assertFalse(deniedException.isConflict());
        assertNotNull(deniedException.auditId());
        assertEquals(64, deniedException.entryHash().length());
        assertEquals(
                initialReceipt.paymentId(),
                bindingAdapter.findByConsentId(activeConsent.consentId()).orElseThrow().paymentId()
        );
        assertTrue(bindingService.verifyAuditIntegrity());

        List<PaymentConsentBindingAuditRecord> trail = bindingService.getAuditTrail(activeConsent.consentId());
        assertEquals(2, trail.size());
        PaymentConsentBindingAuditRecord deniedEntry = trail.get(1);
        assertEquals(2L, deniedEntry.sequence());
        assertEquals(trail.get(0).entryHash(), deniedEntry.previousHash());
        assertEquals(deniedException.entryHash(), deniedEntry.entryHash());
        assertEquals(PaymentConsentBindingAuditRecord.Outcome.DENIED, deniedEntry.outcome());
        assertEquals("CONSUMED", deniedEntry.fromState());
        assertEquals("CONSUMED", deniedEntry.toState());
        assertTrue(deniedEntry.isStatePreserved());
    }
}
