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
import com.xbank.opf.party.domain.model.ConsentEnforcementFailureCategory;
import com.xbank.opf.party.domain.model.ConsentObservabilitySnapshot;
import com.xbank.opf.party.domain.model.ConsentScopeAuditEntry;
import com.xbank.opf.party.domain.model.ConsentScopeEnforcementDecision;
import com.xbank.opf.party.domain.model.ConsentScopeEnforcementException;
import com.xbank.opf.party.domain.model.ConsentScopeIdempotencyConflictException;
import com.xbank.opf.party.domain.model.ConsentScopeIdempotencyRecord;
import com.xbank.opf.party.domain.model.ConsentStatus;
import com.xbank.opf.party.domain.model.ConsentTokenContext;
import com.xbank.opf.party.domain.port.out.AispDataPort;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryAispDataAdapter;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryConsentRepository;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryConsentScopeAuditAdapter;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryConsentScopeIdempotencyAdapter;
import com.xbank.opf.party.infrastructure.adapter.out.telemetry.InMemoryConsentScopeObservabilityAdapter;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Executable BDD scenario driver for {@code opf/opf_consent_scope_enforcement_followup_13.feature} (OPF-149).
 */
final class Opf149ConsentScopeIdempotencyScenarioDriver {

    private static final String VALID_TRACEPARENT = "00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01";

    private InMemoryConsentRepository consentRepository;
    private ConsentManagementService consentService;
    private InMemoryConsentScopeAuditAdapter auditAdapter;
    private InMemoryConsentScopeObservabilityAdapter observabilityAdapter;
    private InMemoryConsentScopeIdempotencyAdapter idempotencyAdapter;
    private AtomicInteger balanceFetchCount;
    private ConsentScopeEnforcementService enforcementService;
    private Consent activeConsent;

    private EnforceConsentScopeUseCase.EnforcedBalanceResult firstBalanceResult;
    private EnforceConsentScopeUseCase.EnforcedBalanceResult replayedBalanceResult;
    private EnforceConsentScopeUseCase.RevocationResult firstRevocationResult;
    private EnforceConsentScopeUseCase.RevocationResult replayedRevocationResult;

    private ConsentScopeEnforcementException scopeOverreachException;
    private ConsentScopeEnforcementException expiredConsentException;
    private ConsentScopeIdempotencyConflictException payloadConflictException;

    void prepareHappyScenario() {
        consentRepository = new InMemoryConsentRepository();
        consentService = new ConsentManagementService(consentRepository, 30L);
        auditAdapter = new InMemoryConsentScopeAuditAdapter();
        observabilityAdapter = new InMemoryConsentScopeObservabilityAdapter();
        idempotencyAdapter = new InMemoryConsentScopeIdempotencyAdapter(128);
        balanceFetchCount = new AtomicInteger();
        InMemoryAispDataAdapter delegateAisp = new InMemoryAispDataAdapter();
        AispDataPort countingAisp = new AispDataPort() {
            @Override
            public List<com.xbank.opf.party.domain.model.AispAccount> findAccounts(int limit) {
                return delegateAisp.findAccounts(limit);
            }

            @Override
            public java.util.Optional<com.xbank.opf.party.domain.model.AispAccount> findAccountById(String accountId) {
                return delegateAisp.findAccountById(accountId);
            }

            @Override
            public List<AispBalance> findBalances(String accountId, int limit) {
                balanceFetchCount.incrementAndGet();
                return delegateAisp.findBalances(accountId, limit);
            }

            @Override
            public List<com.xbank.opf.party.domain.model.AispTransaction> findTransactions(String accountId, int limit) {
                return delegateAisp.findTransactions(accountId, limit);
            }
        };
        enforcementService = new ConsentScopeEnforcementService(
                consentRepository,
                countingAisp,
                auditAdapter,
                observabilityAdapter,
                idempotencyAdapter,
                Clock.systemUTC(),
                true,
                50,
                0.25d,
                4,
                true,
                Duration.ofHours(1),
                false
        );
        Consent created = consentService.createConsent("accounts balances", Duration.ofMinutes(30));
        activeConsent = consentService.authorizeConsent(created.consentId());
        firstBalanceResult = null;
        replayedBalanceResult = null;
        firstRevocationResult = null;
        replayedRevocationResult = null;
        scopeOverreachException = null;
        expiredConsentException = null;
        payloadConflictException = null;
    }

    void processValidDomainRequest() {
        ConsentTokenContext token = ConsentTokenContext.authenticated(
                "tpp-bdd-149",
                Set.of("openfinance:accounts.read", "accounts", "balances"),
                activeConsent.consentId(),
                Instant.now().plusSeconds(600),
                true
        );
        firstBalanceResult = enforcementService.enforceAndReadBalances(
                activeConsent.consentId(),
                "OPF-ACC-001",
                token,
                "ix-bdd-149-bal-1",
                activeConsent.version(),
                VALID_TRACEPARENT,
                "idem-bdd-149-bal-1"
        );
        replayedBalanceResult = enforcementService.enforceAndReadBalances(
                activeConsent.consentId(),
                "OPF-ACC-001",
                token,
                "ix-bdd-149-bal-retry",
                activeConsent.version(),
                VALID_TRACEPARENT,
                "idem-bdd-149-bal-1"
        );
        firstRevocationResult = enforcementService.revokeConsent(
                activeConsent.consentId(),
                activeConsent.version(),
                token,
                "ix-bdd-149-rev-1",
                VALID_TRACEPARENT,
                "idem-bdd-149-rev-1"
        );
        replayedRevocationResult = enforcementService.revokeConsent(
                activeConsent.consentId(),
                activeConsent.version(),
                token,
                "ix-bdd-149-rev-retry",
                VALID_TRACEPARENT,
                "idem-bdd-149-rev-1"
        );
    }

    void assertHappyOutcomeAudited() {
        assertNotNull(firstBalanceResult);
        assertNotNull(replayedBalanceResult);
        assertFalse(firstBalanceResult.idempotentReplay());
        assertTrue(replayedBalanceResult.idempotentReplay());
        assertEquals(firstBalanceResult.auditEntry().auditId(), replayedBalanceResult.originalAuditId());
        assertEquals("CONSENT_SCOPE_IDEMPOTENT_REPLAY", replayedBalanceResult.auditEntry().reasonCode());
        assertEquals(firstBalanceResult.balances(), replayedBalanceResult.balances());
        assertEquals(1, balanceFetchCount.get(), "Idempotent balance replay must not duplicate backing balance fetch");

        assertNotNull(firstRevocationResult);
        assertNotNull(replayedRevocationResult);
        assertFalse(firstRevocationResult.idempotentReplay());
        assertTrue(replayedRevocationResult.idempotentReplay());
        assertEquals(ConsentStatus.REVOKED, firstRevocationResult.status());
        assertEquals(ConsentStatus.REVOKED, replayedRevocationResult.status());
        assertEquals(2L, firstRevocationResult.consentVersion());
        assertEquals(2L, replayedRevocationResult.consentVersion());
        assertEquals(firstRevocationResult.auditEntry().auditId(), replayedRevocationResult.originalAuditId());
        assertEquals("CONSENT_REVOCATION_IDEMPOTENT_REPLAY", replayedRevocationResult.auditEntry().reasonCode());

        assertTrue(enforcementService.verifyAuditIntegrity());
        List<ConsentScopeAuditEntry> trail = enforcementService.getAuditTrail(activeConsent.consentId());
        assertEquals(4, trail.size());

        ConsentObservabilitySnapshot snapshot = enforcementService.getObservabilityDiagnostics();
        assertEquals(ConsentObservabilitySnapshot.HEALTH_HEALTHY, snapshot.healthStatus());
        assertEquals(4L, snapshot.totalRequests());
        assertEquals(4L, snapshot.grantedCount());
        assertEquals(0L, snapshot.deniedCount());
        assertEquals(1L, snapshot.revocationCount());
    }

    void prepareOutOfPolicyScenario() {
        consentRepository = new InMemoryConsentRepository();
        consentService = new ConsentManagementService(consentRepository, 10L);
        auditAdapter = new InMemoryConsentScopeAuditAdapter();
        observabilityAdapter = new InMemoryConsentScopeObservabilityAdapter();
        idempotencyAdapter = new InMemoryConsentScopeIdempotencyAdapter(128);
        enforcementService = new ConsentScopeEnforcementService(
                consentRepository,
                new InMemoryAispDataAdapter(),
                auditAdapter,
                observabilityAdapter,
                idempotencyAdapter,
                Clock.systemUTC(),
                true,
                50,
                0.25d,
                4,
                true,
                Duration.ofHours(1),
                false
        );
        Consent created = consentService.createConsent("accounts", Duration.ofMinutes(10));
        activeConsent = consentService.authorizeConsent(created.consentId());
        scopeOverreachException = null;
        expiredConsentException = null;
        payloadConflictException = null;
    }

    void validateOutOfPolicyRequest() {
        ConsentTokenContext token = ConsentTokenContext.authenticated(
                "tpp-bdd-149",
                Set.of("openfinance:accounts.read", "accounts", "balances"),
                activeConsent.consentId(),
                Instant.now().plus(Duration.ofHours(2)),
                true
        );
        // 1. Out-of-scope request with an idempotency key fails closed and does NOT poison the key
        try {
            enforcementService.enforceScope(
                    activeConsent.consentId(),
                    "balances",
                    token,
                    "ix-bdd-149-overreach",
                    activeConsent.version(),
                    VALID_TRACEPARENT,
                    "idem-bdd-149-neg"
            );
        } catch (ConsentScopeEnforcementException ex) {
            scopeOverreachException = ex;
        }

        // 2. Commit valid accounts scope with the same unpoisoned key, then conflict on different scope
        enforcementService.enforceScope(
                activeConsent.consentId(),
                "accounts",
                token,
                "ix-bdd-149-valid-commit",
                activeConsent.version(),
                VALID_TRACEPARENT,
                "idem-bdd-149-neg"
        );
        try {
            enforcementService.enforceScope(
                    activeConsent.consentId(),
                    "balances",
                    token,
                    "ix-bdd-149-conflict",
                    activeConsent.version(),
                    VALID_TRACEPARENT,
                    "idem-bdd-149-neg"
            );
        } catch (ConsentScopeIdempotencyConflictException ex) {
            payloadConflictException = ex;
        }

        // 3. Expired consent fails closed even when retrying a previously committed key
        ConsentScopeEnforcementService expiredViewService = new ConsentScopeEnforcementService(
                consentRepository,
                new InMemoryAispDataAdapter(),
                auditAdapter,
                observabilityAdapter,
                idempotencyAdapter,
                Clock.fixed(Instant.now().plus(Duration.ofMinutes(20)), ZoneOffset.UTC),
                true,
                50,
                0.25d,
                4,
                true,
                Duration.ofHours(1),
                false
        );
        try {
            expiredViewService.enforceScope(
                    activeConsent.consentId(),
                    "accounts",
                    token,
                    "ix-bdd-149-expired",
                    activeConsent.version(),
                    VALID_TRACEPARENT,
                    "idem-bdd-149-neg"
            );
        } catch (ConsentScopeEnforcementException ex) {
            expiredConsentException = ex;
        }
    }

    void assertDeniedFailClosedWithZeroCorruption() {
        assertNotNull(scopeOverreachException, "Scope overreach must fail closed");
        assertEquals("CONSENT_SCOPE_INSUFFICIENT", scopeOverreachException.reasonCode());
        assertEquals(ConsentEnforcementFailureCategory.SCOPE_VIOLATION, scopeOverreachException.failureCategory());

        assertNotNull(payloadConflictException, "Conflicting key reuse must fail closed");
        assertEquals("IDEMPOTENCY_PAYLOAD_CONFLICT", payloadConflictException.reasonCode());
        assertEquals(ConsentEnforcementFailureCategory.IDEMPOTENCY_CONFLICT, payloadConflictException.failureCategory());
        assertFalse(payloadConflictException.retryable());

        assertNotNull(expiredConsentException, "Expired consent must fail closed even on idempotent retry");
        assertEquals("CONSENT_EXPIRED", expiredConsentException.reasonCode());
        assertEquals(ConsentEnforcementFailureCategory.CONSENT_STATE_FAILURE, expiredConsentException.failureCategory());

        Consent persisted = consentRepository.findById(activeConsent.consentId()).orElseThrow();
        assertEquals(ConsentStatus.EXPIRED, persisted.status());
        assertTrue(enforcementService.verifyAuditIntegrity());

        ConsentScopeIdempotencyRecord retained = idempotencyAdapter
                .find("tpp-bdd-149", "idem-bdd-149-neg", Instant.now())
                .orElseThrow();
        assertEquals("accounts", retained.requestedScope());
        assertEquals(ConsentScopeEnforcementDecision.Outcome.GRANTED, retained.outcome());
    }
}
