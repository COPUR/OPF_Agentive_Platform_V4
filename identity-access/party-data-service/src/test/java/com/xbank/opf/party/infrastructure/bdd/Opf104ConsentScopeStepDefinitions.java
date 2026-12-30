package com.xbank.opf.party.infrastructure.bdd;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import com.xbank.opf.party.application.port.in.EnforceConsentScopeUseCase;
import com.xbank.opf.party.application.service.ConsentManagementService;
import com.xbank.opf.party.application.service.ConsentScopeEnforcementService;
import com.xbank.opf.party.domain.model.Consent;
import com.xbank.opf.party.domain.model.ConsentScopeEnforcementDecision;
import com.xbank.opf.party.domain.model.ConsentScopeEnforcementException;
import com.xbank.opf.party.domain.model.ConsentStatus;
import com.xbank.opf.party.domain.model.ConsentTokenContext;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryAispDataAdapter;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryConsentRepository;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryConsentScopeAuditAdapter;
import io.cucumber.java.en.Given;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Set;

public class Opf104ConsentScopeStepDefinitions {

    private InMemoryConsentRepository consentRepository;
    private ConsentManagementService consentService;
    private InMemoryConsentScopeAuditAdapter auditAdapter;
    private ConsentScopeEnforcementService enforcementService;
    private Consent activeConsent;
    private EnforceConsentScopeUseCase.EnforcedBalanceResult happyResult;
    private ConsentScopeEnforcementException deniedException;

    @Given("the OPF service domain follows choreography reference {string}")
    public void givenChoreographyReference(String choreographyRef) {
        assertNotNull(choreographyRef);
        assertFalse(choreographyRef.isBlank());
        consentRepository = new InMemoryConsentRepository();
        consentService = new ConsentManagementService(consentRepository, 60L);
        auditAdapter = new InMemoryConsentScopeAuditAdapter();
        enforcementService = new ConsentScopeEnforcementService(
                consentRepository,
                new InMemoryAispDataAdapter(),
                auditAdapter,
                Clock.systemUTC()
        );
        activeConsent = consentService.createConsent("accounts balances", Duration.ofMinutes(30));
        consentService.authorizeConsent(activeConsent.consentId());
        happyResult = null;
        deniedException = null;
    }

    @When("a valid domain request for {string} is processed")
    public void whenValidDomainRequestProcessed(String cardId) {
        assertEquals("OPF-104", cardId);
        ConsentTokenContext token = ConsentTokenContext.authenticated(
                "tpp-bdd-client",
                Set.of("openfinance:accounts.read", "balances"),
                activeConsent.consentId(),
                Instant.now().plusSeconds(600),
                true
        );
        happyResult = enforcementService.enforceAndReadBalances(
                activeConsent.consentId(),
                "OPF-ACC-001",
                token,
                "corr-bdd-104-happy"
        );
    }

    @Then("the operation completes atomically and records an auditable outcome")
    public void thenOperationCompletesAtomicallyWithAudit() {
        assertNotNull(happyResult);
        assertEquals(ConsentScopeEnforcementDecision.Outcome.GRANTED, happyResult.decision().outcome());
        assertFalse(happyResult.balances().isEmpty());
        assertEquals(1, auditAdapter.findByConsentId(activeConsent.consentId()).size());
    }

    @Given("a malformed or out-of-policy request for {string}")
    public void givenOutOfPolicyRequest(String cardId) {
        assertEquals("OPF-104", cardId);
        consentRepository = new InMemoryConsentRepository();
        consentService = new ConsentManagementService(consentRepository, 60L);
        auditAdapter = new InMemoryConsentScopeAuditAdapter();
        enforcementService = new ConsentScopeEnforcementService(
                consentRepository,
                new InMemoryAispDataAdapter(),
                auditAdapter,
                Clock.systemUTC()
        );
        activeConsent = consentService.createConsent("accounts", Duration.ofMinutes(30));
        consentService.authorizeConsent(activeConsent.consentId());
        deniedException = null;
    }

    @When("the OPF domain validates the request")
    public void whenOpfDomainValidatesOutOfPolicyRequest() {
        ConsentTokenContext token = ConsentTokenContext.authenticated(
                "tpp-bdd-client",
                Set.of("openfinance:accounts.read", "balances"),
                activeConsent.consentId(),
                Instant.now().plusSeconds(600),
                true
        );
        try {
            enforcementService.enforceAndReadBalances(
                    activeConsent.consentId(),
                    "OPF-ACC-001",
                    token,
                    "corr-bdd-104-deny"
            );
        } catch (ConsentScopeEnforcementException ex) {
            deniedException = ex;
        }
    }

    @Then("it fails closed with an explicit error and zero state corruption")
    public void thenFailsClosedWithZeroStateCorruption() {
        assertNotNull(deniedException, "Out-of-scope request must fail closed");
        assertEquals("CONSENT_SCOPE_INSUFFICIENT", deniedException.reasonCode());
        assertNotNull(deniedException.auditId());
        assertEquals(ConsentStatus.AUTHORISED, consentRepository.findById(activeConsent.consentId()).orElseThrow().status());
        assertEquals(1, auditAdapter.findByConsentId(activeConsent.consentId()).size());
        assertEquals(ConsentScopeEnforcementDecision.Outcome.DENIED, auditAdapter.findByConsentId(activeConsent.consentId()).get(0).outcome());
    }
}
