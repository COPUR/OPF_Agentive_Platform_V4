package com.xbank.opf.party.infrastructure.bdd;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;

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

public class Opf87PaymentConsentBindingStepDefinitions {

    private InMemoryConsentRepository consentRepository;
    private ConsentManagementService consentService;
    private InMemoryPaymentInitiationBindingAdapter bindingAdapter;
    private InMemoryPaymentConsentBindingAuditAdapter auditAdapter;
    private PaymentInitiationConsentBindingService bindingService;
    private Consent activeConsent;
    private PaymentInitiationReceipt happyReceipt;
    private PaymentConsentBindingException deniedException;

    @Given("the OPF service domain follows choreography reference {string}")
    public void givenChoreographyReference(String choreographyRef) {
        assertNotNull(choreographyRef);
        assertFalse(choreographyRef.isBlank());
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
        happyReceipt = null;
        deniedException = null;
    }

    @When("a valid domain request for {string} is processed")
    public void whenValidDomainRequestProcessed(String cardId) {
        assertEquals("OPF-87", cardId);
        PaymentInitiationBindingRequest req = new PaymentInitiationBindingRequest(
                activeConsent.consentId(),
                "idem-bdd-87-1",
                "AE070331234567890123456",
                new BigDecimal("250.00"),
                "AED",
                "tpp-bdd-pisp",
                activeConsent.consentId(),
                "corr-bdd-87-happy"
        );
        happyReceipt = bindingService.initiatePayment(req);
    }

    @Then("the operation completes atomically and records an auditable outcome")
    public void thenOperationCompletesAtomicallyWithAudit() {
        assertNotNull(happyReceipt);
        assertEquals("INITIATED", happyReceipt.status());
        assertNotNull(happyReceipt.auditId());
        assertEquals(1, auditAdapter.findByConsentId(activeConsent.consentId()).size());
        assertEquals(PaymentConsentBindingAuditRecord.Outcome.GRANTED,
                auditAdapter.findByConsentId(activeConsent.consentId()).get(0).outcome());
    }

    @Given("a malformed or out-of-policy request for {string}")
    public void givenOutOfPolicyRequest(String cardId) {
        assertEquals("OPF-87", cardId);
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
        // Consume the single-use consent once so the next initiation is a replay
        bindingService.initiatePayment(new PaymentInitiationBindingRequest(
                activeConsent.consentId(), "idem-bdd-87-orig", "AE070331234567890123456",
                new BigDecimal("100.00"), "AED", "tpp-bdd-pisp", activeConsent.consentId(), "corr-bdd-87-orig"));
        deniedException = null;
    }

    @When("the OPF domain validates the request")
    public void whenOpfDomainValidatesReplayRequest() {
        try {
            bindingService.initiatePayment(new PaymentInitiationBindingRequest(
                    activeConsent.consentId(), "idem-bdd-87-replay", "AE070331234567890123456",
                    new BigDecimal("100.00"), "AED", "tpp-bdd-pisp", activeConsent.consentId(), "corr-bdd-87-replay"));
        } catch (PaymentConsentBindingException ex) {
            deniedException = ex;
        }
    }

    @Then("it fails closed with an explicit error and zero state corruption")
    public void thenFailsClosedWithZeroStateCorruption() {
        assertNotNull(deniedException, "Replayed single-use consent must fail closed");
        assertEquals("CONSENT_ALREADY_CONSUMED", deniedException.reasonCode());
        assertNotNull(deniedException.auditId());
        assertEquals(2, auditAdapter.findByConsentId(activeConsent.consentId()).size());
        assertEquals(PaymentConsentBindingAuditRecord.Outcome.DENIED,
                auditAdapter.findByConsentId(activeConsent.consentId()).get(1).outcome());
    }
}
