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
import com.xbank.opf.party.domain.model.ConsentScopeConcurrencyConflictException;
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
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/**
 * Executable BDD scenario driver for {@code opf/opf_consent_scope_enforcement_followup_7.feature} (OPF-139).
 */
final class Opf139ConsentScopeConcurrencyScenarioDriver {

    private static final int CONCURRENT_WORKERS = 12;

    private InMemoryConsentRepository consentRepository;
    private ConsentManagementService consentService;
    private InMemoryConsentScopeAuditAdapter auditAdapter;
    private ConsentScopeEnforcementService enforcementService;
    private Consent activeConsent;
    private List<EnforceConsentScopeUseCase.EnforcedBalanceResult> concurrentResults;
    private ConsentScopeConcurrencyConflictException conflictException;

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
        Consent created = consentService.createConsent("accounts balances", Duration.ofMinutes(30));
        activeConsent = consentService.authorizeConsent(created.consentId());
        concurrentResults = new ArrayList<>();
        conflictException = null;
    }

    void processValidDomainRequest() {
        ConsentTokenContext token = ConsentTokenContext.authenticated(
                "tpp-bdd-139",
                Set.of("openfinance:accounts.read", "balances"),
                activeConsent.consentId(),
                Instant.now().plusSeconds(600),
                true
        );
        long expectedVersion = activeConsent.version();
        CountDownLatch gate = new CountDownLatch(1);
        try (ExecutorService pool = Executors.newFixedThreadPool(CONCURRENT_WORKERS)) {
            List<Future<EnforceConsentScopeUseCase.EnforcedBalanceResult>> futures = new ArrayList<>();
            for (int i = 0; i < CONCURRENT_WORKERS; i++) {
                final String interactionId = "corr-bdd-139-happy-" + i;
                futures.add(pool.submit(() -> {
                    gate.await();
                    return enforcementService.enforceAndReadBalances(
                            activeConsent.consentId(),
                            "OPF-ACC-001",
                            token,
                            interactionId,
                            expectedVersion
                    );
                }));
            }
            gate.countDown();
            for (Future<EnforceConsentScopeUseCase.EnforcedBalanceResult> future : futures) {
                concurrentResults.add(future.get());
            }
        } catch (Exception ex) {
            throw new IllegalStateException("Concurrent OPF-139 BDD execution failed", ex);
        }
    }

    void assertHappyOutcomeAudited() {
        assertEquals(CONCURRENT_WORKERS, concurrentResults.size());
        long distinctSequences = concurrentResults.stream()
                .map(r -> r.auditEntry().sequence())
                .distinct()
                .count();
        assertEquals(CONCURRENT_WORKERS, distinctSequences);
        for (EnforceConsentScopeUseCase.EnforcedBalanceResult result : concurrentResults) {
            assertEquals(ConsentScopeEnforcementDecision.Outcome.GRANTED, result.decision().outcome());
            assertFalse(result.balances().isEmpty());
            assertEquals(activeConsent.version(), result.consentVersion());
        }
        assertTrue(enforcementService.verifyAuditIntegrity());
        List<ConsentScopeAuditEntry> trail = enforcementService.getAuditTrail(activeConsent.consentId());
        assertEquals(CONCURRENT_WORKERS, trail.size());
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
        Consent created = consentService.createConsent("accounts balances", Duration.ofMinutes(30));
        activeConsent = consentService.authorizeConsent(created.consentId());
        conflictException = null;
    }

    void validateOutOfPolicyRequest() {
        ConsentTokenContext token = ConsentTokenContext.authenticated(
                "tpp-bdd-139",
                Set.of("openfinance:accounts.read", "balances"),
                activeConsent.consentId(),
                Instant.now().plusSeconds(600),
                true
        );
        long staleVersion = activeConsent.version() - 1L;
        try {
            enforcementService.enforceScope(
                    activeConsent.consentId(),
                    "balances",
                    token,
                    "corr-bdd-139-stale",
                    staleVersion
            );
        } catch (ConsentScopeConcurrencyConflictException ex) {
            conflictException = ex;
        }
    }

    void assertDeniedFailClosedWithZeroCorruption() {
        assertNotNull(conflictException, "Stale consent version must fail closed with concurrency conflict");
        assertEquals("CONSENT_VERSION_CONFLICT", conflictException.reasonCode());
        assertEquals(0L, conflictException.expectedVersion());
        assertEquals(1L, conflictException.actualVersion());
        assertNotNull(conflictException.auditId());
        assertEquals(64, conflictException.entryHash().length());
        Consent current = consentRepository.findById(activeConsent.consentId()).orElseThrow();
        assertEquals(ConsentStatus.AUTHORISED, current.status());
        assertEquals(1L, current.version());
        assertTrue(enforcementService.verifyAuditIntegrity());
        List<ConsentScopeAuditEntry> trail = enforcementService.getAuditTrail(activeConsent.consentId());
        assertEquals(1, trail.size());
        assertEquals(ConsentScopeEnforcementDecision.Outcome.DENIED, trail.get(0).outcome());
        assertEquals(conflictException.entryHash(), trail.get(0).entryHash());
    }
}
