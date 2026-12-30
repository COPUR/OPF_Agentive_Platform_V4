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
 * Executable BDD scenario driver for {@code opf/opf_consent_scope_enforcement_followup_5.feature} (OPF-137).
 */
final class Opf137ConsentScopeInputValidationScenarioDriver {

    private InMemoryConsentRepository consentRepository;
    private ConsentManagementService consentService;
    private InMemoryConsentScopeAuditAdapter auditAdapter;
    private ConsentScopeEnforcementService enforcementService;
    private Consent activeConsent;
    private EnforceConsentScopeUseCase.EnforcedScopeResult multiScopeResult;
    private EnforceConsentScopeUseCase.EnforcedBalanceResult balanceResult;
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
        multiScopeResult = null;
        balanceResult = null;
        deniedException = null;
    }

    void processValidDomainRequest() {
        ConsentTokenContext token = ConsentTokenContext.authenticated(
                "tpp-bdd-137",
                Set.of("openfinance:accounts.read", "accounts", "balances"),
                activeConsent.consentId(),
                Instant.now().plusSeconds(600),
                true
        );
        multiScopeResult = enforcementService.enforceScope(
                activeConsent.consentId(),
                "accounts balances",
                token,
                "corr-bdd-137-multi-scope"
        );
        balanceResult = enforcementService.enforceAndReadBalances(
                activeConsent.consentId(),
                "OPF-ACC-001",
                token,
                "corr-bdd-137-balances"
        );
    }

    void assertHappyOutcomeAudited() {
        assertNotNull(multiScopeResult);
        assertEquals(ConsentScopeEnforcementDecision.Outcome.GRANTED, multiScopeResult.decision().outcome());
        assertEquals("accounts balances", multiScopeResult.decision().requestedScope());
        assertNotNull(balanceResult);
        assertFalse(balanceResult.balances().isEmpty());
        assertEquals(2L, balanceResult.auditEntry().sequence());
        assertEquals(multiScopeResult.auditEntry().entryHash(), balanceResult.auditEntry().previousHash());
        assertTrue(enforcementService.verifyAuditIntegrity());
        List<ConsentScopeAuditEntry> trail = enforcementService.getAuditTrail(activeConsent.consentId());
        assertEquals(2, trail.size());
    }

    void prepareMalformedInputScenario() {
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
        deniedException = null;
    }

    void validateMalformedRequest() {
        ConsentTokenContext token = ConsentTokenContext.authenticated(
                "tpp-bdd-137",
                Set.of("openfinance:accounts.read", "accounts", "balances"),
                activeConsent.consentId(),
                Instant.now().plusSeconds(600),
                true
        );
        try {
            enforcementService.enforceAndReadBalances(
                    activeConsent.consentId(),
                    "../etc/passwd",
                    token,
                    "corr-bdd-137-malformed"
            );
        } catch (ConsentScopeEnforcementException ex) {
            deniedException = ex;
        }
    }

    void assertRejectedFailClosedWithZeroCorruption() {
        assertNotNull(deniedException, "Malformed account identifier must fail closed");
        assertEquals("INVALID_ACCOUNT_ID", deniedException.reasonCode());
        assertNotNull(deniedException.auditId());
        assertEquals(64, deniedException.entryHash().length());
        assertEquals(ConsentStatus.AUTHORISED, consentRepository.findById(activeConsent.consentId()).orElseThrow().status());
        assertTrue(enforcementService.verifyAuditIntegrity());
        List<ConsentScopeAuditEntry> trail = enforcementService.getAuditTrail(activeConsent.consentId());
        assertEquals(1, trail.size());
        assertEquals(ConsentScopeEnforcementDecision.Outcome.DENIED, trail.get(0).outcome());
        assertEquals("INVALID_ACCOUNT_ID", trail.get(0).reasonCode());
    }
}
