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
 * Executable step definitions backing OPF-130, OPF-131, and OPF-134 Open Finance domain feature scenarios.
 */
public class Opf131PaymentConsentIdempotencyStepDefinitions {

    private final Opf130ConsentScopeIdempotencyScenarioDriver opf130Driver =
            new Opf130ConsentScopeIdempotencyScenarioDriver();
    private final Opf134ConsentScopeAuditScenarioDriver opf134Driver = new Opf134ConsentScopeAuditScenarioDriver();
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
        opf130Driver.prepareHappyScenario();
        opf134Driver.prepareHappyScenario();
    }

    @When("a valid domain request for {string} is processed")
    public void whenValidDomainRequestProcessed(String cardId) {
        activeCardId = cardId;
        if ("OPF-130".equals(cardId)) {
            opf130Driver.processValidDomainRequest();
            return;
        }
        if ("OPF-134".equals(cardId)) {
            opf134Driver.processValidDomainRequest();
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
        if ("OPF-130".equals(activeCardId)) {
            opf130Driver.assertHappyOutcomeAudited();
            return;
        }
        if ("OPF-134".equals(activeCardId)) {
            opf134Driver.assertHappyOutcomeAudited();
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
        if ("OPF-130".equals(cardId)) {
            opf130Driver.prepareOutOfPolicyScenario();
            return;
        }
        if ("OPF-134".equals(cardId)) {
            opf134Driver.prepareOutOfPolicyScenario();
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
        if ("OPF-130".equals(activeCardId)) {
            opf130Driver.validateOutOfPolicyRequest();
            return;
        }
        if ("OPF-134".equals(activeCardId)) {
            opf134Driver.validateOutOfPolicyRequest();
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
        if ("OPF-130".equals(activeCardId)) {
            opf130Driver.assertDeniedFailClosedWithZeroCorruption();
            return;
        }
        if ("OPF-134".equals(activeCardId)) {
            opf134Driver.assertDeniedFailClosedWithZeroCorruption();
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
