package com.xbank.opf.party.infrastructure.bdd;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.xbank.opf.party.application.port.in.EnforceConsentScopeUseCase;
import com.xbank.opf.party.application.service.ConsentManagementService;
import com.xbank.opf.party.application.service.ConsentScopeEnforcementService;
import com.xbank.opf.party.domain.model.Consent;
import com.xbank.opf.party.domain.model.ConsentScopeAuditEntry;
import com.xbank.opf.party.domain.model.ConsentScopeEnforcementDecision;
import com.xbank.opf.party.domain.model.ConsentScopeEnforcementException;
import com.xbank.opf.party.domain.model.ConsentStatus;
import com.xbank.opf.party.domain.model.ConsentTokenContext;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryAispDataAdapter;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryConsentRepository;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryConsentScopeAuditAdapter;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Set;

/**
 * Executable BDD scenario driver for {@code opf/opf_consent_scope_enforcement_followup_3.feature} (OPF-134).
 */
final class Opf134ConsentScopeAuditScenarioDriver {

    private InMemoryConsentRepository consentRepository;
    private ConsentManagementService consentService;
    private InMemoryConsentScopeAuditAdapter auditAdapter;
    private ConsentScopeEnforcementService enforcementService;
    private Consent activeConsent;
    private EnforceConsentScopeUseCase.EnforcedBalanceResult happyResult;
    private ConsentScopeEnforcementException deniedException;

    void prepareHappyScenario() {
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

    void processValidDomainRequest() {
        ConsentTokenContext token = ConsentTokenContext.authenticated(
                "tpp-bdd-134",
                Set.of("openfinance:accounts.read", "balances"),
                activeConsent.consentId(),
                Instant.now().plusSeconds(600),
                true
        );
        happyResult = enforcementService.enforceAndReadBalances(
                activeConsent.consentId(),
                "OPF-ACC-001",
                token,
                "corr-bdd-134-happy"
        );
    }

    void assertHappyOutcomeAudited() {
        assertNotNull(happyResult);
        assertEquals(ConsentScopeEnforcementDecision.Outcome.GRANTED, happyResult.decision().outcome());
        assertFalse(happyResult.balances().isEmpty());
        assertEquals(1L, happyResult.auditEntry().sequence());
        assertEquals(ConsentScopeAuditEntry.GENESIS_HASH, happyResult.auditEntry().previousHash());
        assertTrue(enforcementService.verifyAuditIntegrity());
        List<ConsentScopeAuditEntry> trail = enforcementService.getAuditTrail(activeConsent.consentId());
        assertEquals(1, trail.size());
        assertEquals(ConsentScopeEnforcementDecision.Outcome.GRANTED, trail.get(0).outcome());
    }

    void prepareOutOfPolicyScenario() {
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

    void validateOutOfPolicyRequest() {
        ConsentTokenContext token = ConsentTokenContext.authenticated(
                "tpp-bdd-134",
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
                    "corr-bdd-134-deny"
            );
        } catch (ConsentScopeEnforcementException ex) {
            deniedException = ex;
        }
    }

    void assertDeniedFailClosedWithZeroCorruption() {
        assertNotNull(deniedException, "Out-of-scope request must fail closed");
        assertEquals("CONSENT_SCOPE_INSUFFICIENT", deniedException.reasonCode());
        assertNotNull(deniedException.auditId());
        assertEquals(64, deniedException.entryHash().length());
        assertEquals(ConsentStatus.AUTHORISED, consentRepository.findById(activeConsent.consentId()).orElseThrow().status());
        assertTrue(enforcementService.verifyAuditIntegrity());
        List<ConsentScopeAuditEntry> trail = enforcementService.getAuditTrail(activeConsent.consentId());
        assertEquals(1, trail.size());
        assertEquals(ConsentScopeEnforcementDecision.Outcome.DENIED, trail.get(0).outcome());
        assertEquals(deniedException.entryHash(), trail.get(0).entryHash());
    }
}
