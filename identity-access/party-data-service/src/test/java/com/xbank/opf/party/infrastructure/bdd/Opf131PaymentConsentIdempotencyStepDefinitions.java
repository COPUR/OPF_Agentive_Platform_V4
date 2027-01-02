package com.xbank.opf.party.infrastructure.bdd;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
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
import io.cucumber.java.en.Given;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.util.List;

/**
 * Executable step definitions backing OPF-131, OPF-134, OPF-136, OPF-139, OPF-147, OPF-148, OPF-149, and OPF-155 Open Finance domain feature scenarios.
 */
public class Opf131PaymentConsentIdempotencyStepDefinitions {

    private final Opf134ConsentScopeAuditScenarioDriver opf134Driver = new Opf134ConsentScopeAuditScenarioDriver();
    private final Opf136PaymentConsentAuditScenarioDriver opf136Driver = new Opf136PaymentConsentAuditScenarioDriver();
    private final Opf139ConsentScopeConcurrencyScenarioDriver opf139Driver = new Opf139ConsentScopeConcurrencyScenarioDriver();
    private final Opf147ConsentScopeObservabilityScenarioDriver opf147Driver = new Opf147ConsentScopeObservabilityScenarioDriver();
    private final Opf148PaymentConsentObservabilityScenarioDriver opf148Driver = new Opf148PaymentConsentObservabilityScenarioDriver();
    private final Opf149ConsentScopeIdempotencyScenarioDriver opf149Driver = new Opf149ConsentScopeIdempotencyScenarioDriver();
    private final Opf155PaymentConsentInputValidationScenarioDriver opf155Driver = new Opf155PaymentConsentInputValidationScenarioDriver();
    private String activeCardId;
    private InMemoryConsentRepository consentRepository;
    private ConsentManagementService consentService;
    private InMemoryPaymentInitiationBindingAdapter bindingAdapter;
    private InMemoryPaymentConsentBindingAuditAdapter auditAdapter;
    private PaymentInitiationConsentBindingService bindingService;
    private Consent activeConsent;
    private PaymentInitiationReceipt firstReceipt;
    private PaymentInitiationReceipt replayedReceipt;
    private PaymentConsentBindingException deniedException;

    @Given("the OPF service domain follows choreography reference {string}")
    public void givenChoreographyReference(String choreographyRef) {
        assertNotNull(choreographyRef);
        assertFalse(choreographyRef.isBlank());
        activeCardId = null;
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
        firstReceipt = null;
        replayedReceipt = null;
        deniedException = null;
        opf134Driver.prepareHappyScenario();
        opf136Driver.prepareHappyScenario();
        opf139Driver.prepareHappyScenario();
        opf147Driver.prepareHappyScenario();
        opf148Driver.prepareHappyScenario();
        opf149Driver.prepareHappyScenario();
        opf155Driver.prepareHappyScenario();
    }

    @When("a valid domain request for {string} is processed")
    public void whenValidDomainRequestProcessed(String cardId) {
        activeCardId = cardId;
        if ("OPF-134".equals(cardId)) {
            opf134Driver.processValidDomainRequest();
            return;
        }
        if ("OPF-136".equals(cardId)) {
            opf136Driver.processValidDomainRequest();
            return;
        }
        if ("OPF-139".equals(cardId)) {
            opf139Driver.processValidDomainRequest();
            return;
        }
        if ("OPF-147".equals(cardId)) {
            opf147Driver.processValidDomainRequest();
            return;
        }
        if ("OPF-148".equals(cardId)) {
            opf148Driver.processValidDomainRequest();
            return;
        }
        if ("OPF-149".equals(cardId)) {
            opf149Driver.processValidDomainRequest();
            return;
        }
        if ("OPF-155".equals(cardId)) {
            opf155Driver.processValidDomainRequest();
            return;
        }
        assertEquals("OPF-131", cardId);
        PaymentInitiationBindingRequest initial = new PaymentInitiationBindingRequest(
                activeConsent.consentId(),
                "idem-bdd-131-1",
                "AE070331234567890123456",
                new BigDecimal("250.00"),
                "AED",
                "tpp-bdd-pisp",
                activeConsent.consentId(),
                "corr-bdd-131-happy-1"
        );
        firstReceipt = bindingService.initiatePayment(initial);
        PaymentInitiationBindingRequest repeated = new PaymentInitiationBindingRequest(
                activeConsent.consentId(),
                "idem-bdd-131-1",
                "AE070331234567890123456",
                new BigDecimal("250.0"),
                "aed",
                "tpp-bdd-pisp",
                activeConsent.consentId(),
                "corr-bdd-131-happy-retry"
        );
        replayedReceipt = bindingService.initiatePayment(repeated);
    }

    @Then("the operation completes atomically and records an auditable outcome")
    public void thenOperationCompletesAtomicallyWithAudit() {
        if ("OPF-134".equals(activeCardId)) {
            opf134Driver.assertHappyOutcomeAudited();
            return;
        }
        if ("OPF-136".equals(activeCardId)) {
            opf136Driver.assertHappyOutcomeAudited();
            return;
        }
        if ("OPF-139".equals(activeCardId)) {
            opf139Driver.assertHappyOutcomeAudited();
            return;
        }
        if ("OPF-147".equals(activeCardId)) {
            opf147Driver.assertHappyOutcomeAudited();
            return;
        }
        if ("OPF-148".equals(activeCardId)) {
            opf148Driver.assertHappyOutcomeAudited();
            return;
        }
        if ("OPF-149".equals(activeCardId)) {
            opf149Driver.assertHappyOutcomeAudited();
            return;
        }
        if ("OPF-155".equals(activeCardId)) {
            opf155Driver.assertHappyOutcomeAudited();
            return;
        }
        assertNotNull(firstReceipt);
        assertNotNull(replayedReceipt);
        assertEquals("INITIATED", firstReceipt.status());
        assertFalse(firstReceipt.idempotentReplay());
        assertTrue(replayedReceipt.idempotentReplay());
        assertEquals(firstReceipt.paymentId(), replayedReceipt.paymentId());
        assertEquals(firstReceipt.payloadFingerprint(), replayedReceipt.payloadFingerprint());
        List<PaymentConsentBindingAuditRecord> audits = auditAdapter.findByConsentId(activeConsent.consentId());
        assertEquals(2, audits.size());
        assertEquals(PaymentConsentBindingAuditRecord.Outcome.GRANTED, audits.get(0).outcome());
        assertEquals(PaymentConsentBindingAuditRecord.Outcome.IDEMPOTENT_REPLAY, audits.get(1).outcome());
    }

    @Given("a malformed or out-of-policy request for {string}")
    public void givenOutOfPolicyRequest(String cardId) {
        activeCardId = cardId;
        if ("OPF-134".equals(cardId)) {
            opf134Driver.prepareOutOfPolicyScenario();
            return;
        }
        if ("OPF-136".equals(cardId)) {
            opf136Driver.prepareOutOfPolicyScenario();
            return;
        }
        if ("OPF-139".equals(cardId)) {
            opf139Driver.prepareOutOfPolicyScenario();
            return;
        }
        if ("OPF-147".equals(cardId)) {
            opf147Driver.prepareOutOfPolicyScenario();
            return;
        }
        if ("OPF-148".equals(cardId)) {
            opf148Driver.prepareOutOfPolicyScenario();
            return;
        }
        if ("OPF-149".equals(cardId)) {
            opf149Driver.prepareOutOfPolicyScenario();
            return;
        }
        if ("OPF-155".equals(cardId)) {
            opf155Driver.prepareOutOfPolicyScenario();
            return;
        }
        assertEquals("OPF-131", cardId);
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
        firstReceipt = bindingService.initiatePayment(new PaymentInitiationBindingRequest(
                activeConsent.consentId(),
                "idem-bdd-131-orig",
                "AE070331234567890123456",
                new BigDecimal("100.00"),
                "AED",
                "tpp-bdd-pisp",
                activeConsent.consentId(),
                "corr-bdd-131-orig"
        ));
        deniedException = null;
    }

    @When("the OPF domain validates the request")
    public void whenOpfDomainValidatesReplayRequest() {
        if ("OPF-134".equals(activeCardId)) {
            opf134Driver.validateOutOfPolicyRequest();
            return;
        }
        if ("OPF-136".equals(activeCardId)) {
            opf136Driver.validateOutOfPolicyRequest();
            return;
        }
        if ("OPF-139".equals(activeCardId)) {
            opf139Driver.validateOutOfPolicyRequest();
            return;
        }
        if ("OPF-147".equals(activeCardId)) {
            opf147Driver.validateOutOfPolicyRequest();
            return;
        }
        if ("OPF-148".equals(activeCardId)) {
            opf148Driver.validateOutOfPolicyRequest();
            return;
        }
        if ("OPF-149".equals(activeCardId)) {
            opf149Driver.validateOutOfPolicyRequest();
            return;
        }
        if ("OPF-155".equals(activeCardId)) {
            opf155Driver.validateOutOfPolicyRequest();
            return;
        }
        try {
            bindingService.initiatePayment(new PaymentInitiationBindingRequest(
                    activeConsent.consentId(),
                    "idem-bdd-131-replay-new-key",
                    "AE070331234567890123456",
                    new BigDecimal("100.00"),
                    "AED",
                    "tpp-bdd-pisp",
                    activeConsent.consentId(),
                    "corr-bdd-131-replay"
            ));
        } catch (PaymentConsentBindingException ex) {
            deniedException = ex;
        }
    }

    @Then("it fails closed with an explicit error and zero state corruption")
    public void thenFailsClosedWithZeroStateCorruption() {
        if ("OPF-134".equals(activeCardId)) {
            opf134Driver.assertDeniedFailClosedWithZeroCorruption();
            return;
        }
        if ("OPF-136".equals(activeCardId)) {
            opf136Driver.assertDeniedFailClosedWithZeroCorruption();
            return;
        }
        if ("OPF-139".equals(activeCardId)) {
            opf139Driver.assertDeniedFailClosedWithZeroCorruption();
            return;
        }
        if ("OPF-147".equals(activeCardId)) {
            opf147Driver.assertDeniedFailClosedWithZeroCorruption();
            return;
        }
        if ("OPF-148".equals(activeCardId)) {
            opf148Driver.assertDeniedFailClosedWithZeroCorruption();
            return;
        }
        if ("OPF-149".equals(activeCardId)) {
            opf149Driver.assertDeniedFailClosedWithZeroCorruption();
            return;
        }
        if ("OPF-155".equals(activeCardId)) {
            opf155Driver.assertDeniedFailClosedWithZeroCorruption();
            return;
        }
        assertNotNull(deniedException, "Replayed single-use consent must fail closed");
        assertEquals("CONSENT_ALREADY_CONSUMED", deniedException.reasonCode());
        assertFalse(deniedException.isConflict());
        assertNotNull(deniedException.auditId());
        assertEquals(firstReceipt.paymentId(), bindingAdapter.findByConsentId(activeConsent.consentId()).orElseThrow().paymentId());
        List<PaymentConsentBindingAuditRecord> audits = auditAdapter.findByConsentId(activeConsent.consentId());
        assertEquals(2, audits.size());
        assertEquals(PaymentConsentBindingAuditRecord.Outcome.DENIED, audits.get(1).outcome());
    }
}
