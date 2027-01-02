package com.xbank.opf.party.infrastructure.bdd;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.xbank.opf.party.application.port.in.EnforceConsentScopeUseCase;
import com.xbank.opf.party.application.service.ConsentManagementService;
import com.xbank.opf.party.application.service.ConsentScopeEnforcementService;
import com.xbank.opf.party.domain.model.AispBalance;
import com.xbank.opf.party.domain.model.Consent;
import com.xbank.opf.party.domain.model.ConsentRecoveryPolicy;
import com.xbank.opf.party.domain.model.ConsentScopeAuditEntry;
import com.xbank.opf.party.domain.model.ConsentScopeEnforcementDecision;
import com.xbank.opf.party.domain.model.ConsentScopeEnforcementException;
import com.xbank.opf.party.domain.model.ConsentStatus;
import com.xbank.opf.party.domain.model.ConsentTokenContext;
import com.xbank.opf.party.domain.model.RecoveryCircuitState;
import com.xbank.opf.party.domain.model.TransientDownstreamFailureException;
import com.xbank.opf.party.domain.port.out.AispDataPort;
import com.xbank.opf.party.domain.port.out.ConsentRepositoryPort;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryAispDataAdapter;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryConsentRepository;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryConsentScopeAuditAdapter;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Executable BDD scenario driver for {@code opf/opf_consent_scope_enforcement_followup_9.feature} (OPF-145).
 */
final class Opf145ConsentScopeRecoveryScenarioDriver {

    private InMemoryConsentRepository consentRepository;
    private ConsentManagementService consentService;
    private InMemoryConsentScopeAuditAdapter auditAdapter;
    private ConsentScopeEnforcementService enforcementService;
    private Consent activeConsent;
    private AtomicInteger repoFailuresRemaining;
    private AtomicInteger aispFailuresRemaining;
    private EnforceConsentScopeUseCase.EnforcedBalanceResult recoveredBalanceResult;
    private ConsentScopeEnforcementException deniedException;

    void prepareHappyScenario() {
        consentRepository = new InMemoryConsentRepository();
        consentService = new ConsentManagementService(consentRepository, 60L);
        auditAdapter = new InMemoryConsentScopeAuditAdapter();
        repoFailuresRemaining = new AtomicInteger(1);
        aispFailuresRemaining = new AtomicInteger(1);
        InMemoryAispDataAdapter backingAisp = new InMemoryAispDataAdapter();

        ConsentRepositoryPort flakyRepo = new ConsentRepositoryPort() {
            @Override
            public Consent save(Consent consent) {
                return consentRepository.save(consent);
            }

            @Override
            public Optional<Consent> findById(String consentId) {
                if (repoFailuresRemaining.getAndDecrement() > 0) {
                    throw new TransientDownstreamFailureException(
                            "CONSENT_REPOSITORY", "Transient MongoDB socket timeout");
                }
                return consentRepository.findById(consentId);
            }

            @Override
            public boolean compareAndSet(Consent updated, long expectedVersion) {
                return consentRepository.compareAndSet(updated, expectedVersion);
            }
        };

        AispDataPort flakyAisp = new AispDataPort() {
            @Override
            public List<com.xbank.opf.party.domain.model.AispAccount> findAccounts(int limit) {
                return backingAisp.findAccounts(limit);
            }

            @Override
            public Optional<com.xbank.opf.party.domain.model.AispAccount> findAccountById(String accountId) {
                return backingAisp.findAccountById(accountId);
            }

            @Override
            public List<AispBalance> findBalances(String accountId, int limit) {
                if (aispFailuresRemaining.getAndDecrement() > 0) {
                    throw new TransientDownstreamFailureException(
                            "AISP_DATA_PORT", "Transient AISP backend 503");
                }
                return backingAisp.findBalances(accountId, limit);
            }

            @Override
            public List<com.xbank.opf.party.domain.model.AispTransaction> findTransactions(String accountId, int limit) {
                return backingAisp.findTransactions(accountId, limit);
            }
        };

        enforcementService = new ConsentScopeEnforcementService(
                flakyRepo,
                flakyAisp,
                auditAdapter,
                Clock.systemUTC(),
                ConsentRecoveryPolicy.defaults()
        );
        Consent created = consentService.createConsent("accounts balances", Duration.ofMinutes(30));
        activeConsent = consentService.authorizeConsent(created.consentId());
        recoveredBalanceResult = null;
        deniedException = null;
    }

    void processValidDomainRequest() {
        ConsentTokenContext token = ConsentTokenContext.authenticated(
                "tpp-bdd-145",
                Set.of("openfinance:accounts.read", "balances"),
                activeConsent.consentId(),
                Instant.now().plusSeconds(600),
                true
        );
        recoveredBalanceResult = enforcementService.enforceAndReadBalances(
                activeConsent.consentId(),
                "OPF-ACC-001",
                token,
                "ix-bdd-145-ok",
                activeConsent.version()
        );
    }

    void assertHappyOutcomeAudited() {
        assertNotNull(recoveredBalanceResult);
        assertEquals(ConsentScopeEnforcementDecision.Outcome.GRANTED, recoveredBalanceResult.decision().outcome());
        assertFalse(recoveredBalanceResult.balances().isEmpty());
        assertEquals(activeConsent.version(), recoveredBalanceResult.consentVersion());
        assertEquals(RecoveryCircuitState.CLOSED,
                enforcementService.getRecoveryStatus("CONSENT_REPOSITORY").circuitState());
        assertEquals(RecoveryCircuitState.CLOSED,
                enforcementService.getRecoveryStatus("AISP_DATA_PORT").circuitState());
        assertTrue(enforcementService.getRecoveryStatus("CONSENT_REPOSITORY").totalRecoveredCalls() >= 1L);
        assertTrue(enforcementService.getRecoveryStatus("AISP_DATA_PORT").totalRecoveredCalls() >= 1L);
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
                Clock.systemUTC(),
                ConsentRecoveryPolicy.defaults()
        );
        Consent created = consentService.createConsent("accounts", Duration.ofMinutes(30));
        activeConsent = consentService.authorizeConsent(created.consentId());
        deniedException = null;
    }

    void validateOutOfPolicyRequest() {
        ConsentTokenContext token = ConsentTokenContext.authenticated(
                "tpp-bdd-145",
                Set.of("openfinance:accounts.read", "accounts", "balances"),
                activeConsent.consentId(),
                Instant.now().plusSeconds(600),
                true
        );
        try {
            enforcementService.enforceScope(
                    activeConsent.consentId(),
                    "balances",
                    token,
                    "ix-bdd-145-deny",
                    activeConsent.version()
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
        Consent persisted = consentRepository.findById(activeConsent.consentId()).orElseThrow();
        assertEquals(ConsentStatus.AUTHORISED, persisted.status());
        assertEquals(1L, persisted.version());
        assertEquals(RecoveryCircuitState.CLOSED,
                enforcementService.getRecoveryStatus("CONSENT_REPOSITORY").circuitState());
        assertEquals(0, enforcementService.getRecoveryStatus("CONSENT_REPOSITORY").consecutiveFailures());
        assertTrue(enforcementService.verifyAuditIntegrity());
        List<ConsentScopeAuditEntry> trail = enforcementService.getAuditTrail(activeConsent.consentId());
        assertEquals(1, trail.size());
        assertEquals(ConsentScopeEnforcementDecision.Outcome.DENIED, trail.get(0).outcome());
        assertEquals(deniedException.entryHash(), trail.get(0).entryHash());
    }
}
