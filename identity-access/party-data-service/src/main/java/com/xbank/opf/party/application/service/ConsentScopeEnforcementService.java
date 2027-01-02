package com.xbank.opf.party.application.service;

import com.xbank.opf.party.application.port.in.EnforceConsentScopeUseCase;
import com.xbank.opf.party.domain.model.AispAccountNotFoundException;
import com.xbank.opf.party.domain.model.AispBalance;
import com.xbank.opf.party.domain.model.Consent;
import com.xbank.opf.party.domain.model.ConsentRecoveryPolicy;
import com.xbank.opf.party.domain.model.ConsentScope;
import com.xbank.opf.party.domain.model.ConsentScopeAuditEntry;
import com.xbank.opf.party.domain.model.ConsentScopeConcurrencyConflictException;
import com.xbank.opf.party.domain.model.ConsentScopeEnforcementDecision;
import com.xbank.opf.party.domain.model.ConsentScopeEnforcementException;
import com.xbank.opf.party.domain.model.ConsentScopeRecoveryUnavailableException;
import com.xbank.opf.party.domain.model.ConsentStatus;
import com.xbank.opf.party.domain.model.ConsentTokenContext;
import com.xbank.opf.party.domain.model.DownstreamRecoveryStatus;
import com.xbank.opf.party.domain.model.InvalidConsentScopeException;
import com.xbank.opf.party.domain.model.RecoveryCircuitState;
import com.xbank.opf.party.domain.model.TransientDownstreamFailureException;
import com.xbank.opf.party.domain.port.out.AispDataPort;
import com.xbank.opf.party.domain.port.out.ConsentRepositoryPort;
import com.xbank.opf.party.domain.port.out.ConsentScopeAuditPort;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Supplier;

/**
 * Single-domain hexagonal application service validating Open Finance consent scopes fail-closed,
 * serializing per-consent critical sections with bounded striped locks and optimistic CAS versioning,
 * recovering from transient downstream failures via bounded retries and per-dependency circuit breakers,
 * and appending every granted or denied transition into a tamper-evident hash-chained audit trail
 * (OPF-134, OPF-139, OPF-145).
 */
public class ConsentScopeEnforcementService implements EnforceConsentScopeUseCase {

    public static final String DEP_CONSENT_REPOSITORY = "CONSENT_REPOSITORY";
    public static final String DEP_AISP_DATA_PORT = "AISP_DATA_PORT";
    public static final String DEP_CONSENT_AUDIT_PORT = "CONSENT_AUDIT_PORT";

    private static final int LOCK_STRIPES = 64;

    private final ConsentRepositoryPort consentRepository;
    private final AispDataPort aispDataPort;
    private final ConsentScopeAuditPort auditPort;
    private final Clock clock;
    private final ConsentRecoveryPolicy recoveryPolicy;
    private final ReentrantLock[] consentLocks;
    private final Map<String, DependencyCircuitBreaker> circuitBreakers;

    public ConsentScopeEnforcementService(
            ConsentRepositoryPort consentRepository,
            AispDataPort aispDataPort,
            ConsentScopeAuditPort auditPort,
            Clock clock
    ) {
        this(consentRepository, aispDataPort, auditPort, clock, ConsentRecoveryPolicy.defaults());
    }

    public ConsentScopeEnforcementService(
            ConsentRepositoryPort consentRepository,
            AispDataPort aispDataPort,
            ConsentScopeAuditPort auditPort,
            Clock clock,
            ConsentRecoveryPolicy recoveryPolicy
    ) {
        this.consentRepository = Objects.requireNonNull(consentRepository, "consentRepository is required");
        this.aispDataPort = Objects.requireNonNull(aispDataPort, "aispDataPort is required");
        this.auditPort = Objects.requireNonNull(auditPort, "auditPort is required");
        this.clock = Objects.requireNonNull(clock, "clock is required");
        this.recoveryPolicy = Objects.requireNonNull(recoveryPolicy, "recoveryPolicy is required");
        this.consentLocks = new ReentrantLock[LOCK_STRIPES];
        for (int i = 0; i < LOCK_STRIPES; i++) {
            this.consentLocks[i] = new ReentrantLock();
        }
        Map<String, DependencyCircuitBreaker> breakers = new LinkedHashMap<>();
        breakers.put(DEP_CONSENT_REPOSITORY, new DependencyCircuitBreaker());
        breakers.put(DEP_AISP_DATA_PORT, new DependencyCircuitBreaker());
        breakers.put(DEP_CONSENT_AUDIT_PORT, new DependencyCircuitBreaker());
        this.circuitBreakers = Map.copyOf(breakers);
    }

    @Override
    public EnforcedScopeResult enforceScope(
            String consentId,
            String requestedScope,
            ConsentTokenContext tokenContext,
            String interactionId,
            Long expectedVersion
    ) {
        Instant now = clock.instant();
        String clientId = tokenContext == null ? null : tokenContext.clientId();
        String trimmedConsentId = trimOrNull(consentId);
        String trimmedScope = trimOrNull(requestedScope);

        validateTokenPreconditions(trimmedConsentId, clientId, interactionId, trimmedScope, tokenContext, now);
        if (trimmedConsentId == null || trimmedScope == null) {
            throw deny(trimmedConsentId, clientId, interactionId, trimmedScope, null,
                    "INVALID_SCOPE_REQUEST", "Consent ID and requested scope are required", now);
        }
        validateTokenConsentBinding(trimmedConsentId, clientId, interactionId, trimmedScope, tokenContext, now);

        ConsentScope parsedRequested;
        try {
            parsedRequested = ConsentScope.parseRequired(trimmedScope);
        } catch (InvalidConsentScopeException ex) {
            throw deny(trimmedConsentId, clientId, interactionId, trimmedScope, null,
                    "INVALID_SCOPE_REQUEST", ex.getMessage(), now);
        }

        ReentrantLock stripeLock = lockFor(trimmedConsentId);
        stripeLock.lock();
        try {
            Consent consent = findConsentWithRecovery(
                    trimmedConsentId, clientId, interactionId, trimmedScope, now).orElse(null);
            if (consent == null) {
                throw deny(trimmedConsentId, clientId, interactionId, trimmedScope, null,
                        "CONSENT_NOT_FOUND", "Consent not found: " + trimmedConsentId, now);
            }

            Consent refreshed = consent.expireIfNeeded(now);
            if (!refreshed.equals(consent)
                    && !compareAndSetWithRecovery(refreshed, consent.version(), trimmedConsentId, clientId,
                            interactionId, trimmedScope, consent.scope().asOAuthScope(), now)) {
                long actualVersion = findConsentWithRecovery(
                        trimmedConsentId, clientId, interactionId, trimmedScope, now)
                        .map(Consent::version)
                        .orElse(consent.version());
                throw denyConflict(trimmedConsentId, clientId, interactionId, trimmedScope,
                        consent.scope().asOAuthScope(), "CONSENT_CONCURRENCY_CONFLICT",
                        "Concurrent consent state modification detected during expiry evaluation",
                        consent.version(), actualVersion, now);
            }

            String grantedScope = refreshed.scope().asOAuthScope();
            if (expectedVersion != null && refreshed.version() != expectedVersion) {
                throw denyConflict(trimmedConsentId, clientId, interactionId, trimmedScope, grantedScope,
                        "CONSENT_VERSION_CONFLICT",
                        "Stale consent version: expected " + expectedVersion + " but current is " + refreshed.version(),
                        expectedVersion, refreshed.version(), now);
            }

            if (refreshed.status() == ConsentStatus.EXPIRED) {
                throw deny(trimmedConsentId, clientId, interactionId, trimmedScope, grantedScope,
                        "CONSENT_EXPIRED", "Consent has expired; re-authentication is required", now);
            }
            if (refreshed.status() == ConsentStatus.REVOKED) {
                throw deny(trimmedConsentId, clientId, interactionId, trimmedScope, grantedScope,
                        "CONSENT_REVOKED", "Consent has been revoked", now);
            }
            if (refreshed.status() != ConsentStatus.AUTHORISED) {
                throw deny(trimmedConsentId, clientId, interactionId, trimmedScope, grantedScope,
                        "CONSENT_NOT_AUTHORISED", "Consent is not authorised", now);
            }
            if (!refreshed.scope().includes(parsedRequested)) {
                throw deny(trimmedConsentId, clientId, interactionId, trimmedScope, grantedScope,
                        "CONSENT_SCOPE_INSUFFICIENT", "Requested scope exceeds authorised consent scope", now);
            }
            if (!tokenContext.hasScope(trimmedScope)) {
                throw deny(trimmedConsentId, clientId, interactionId, trimmedScope, grantedScope,
                        "TOKEN_SCOPE_INSUFFICIENT", "Access token does not include requested scope", now);
            }

            String auditId = "aud-scope-" + UUID.randomUUID();
            ConsentScopeAuditEntry entry = appendAuditWithRecovery(
                    auditId,
                    trimmedConsentId,
                    clientId,
                    interactionId,
                    ConsentScopeEnforcementDecision.Outcome.GRANTED,
                    "CONSENT_SCOPE_GRANTED",
                    trimmedScope,
                    grantedScope,
                    now
            );
            ConsentScopeEnforcementDecision decision = new ConsentScopeEnforcementDecision(
                    ConsentScopeEnforcementDecision.Outcome.GRANTED,
                    "CONSENT_SCOPE_GRANTED",
                    trimmedConsentId,
                    trimmedScope,
                    grantedScope,
                    clientId,
                    interactionId,
                    now
            );
            return new EnforcedScopeResult(decision, entry, refreshed.version());
        } finally {
            stripeLock.unlock();
        }
    }

    @Override
    public EnforcedBalanceResult enforceAndReadBalances(
            String consentId,
            String accountId,
            ConsentTokenContext tokenContext,
            String interactionId,
            Long expectedVersion
    ) {
        EnforcedScopeResult enforced = enforceScope(consentId, "balances", tokenContext, interactionId, expectedVersion);
        Instant now = clock.instant();
        String clientId = tokenContext == null ? null : tokenContext.clientId();
        List<AispBalance> balances = executeWithRecovery(
                DEP_AISP_DATA_PORT,
                () -> aispDataPort.findBalances(accountId, 50),
                enforced.decision().consentId(),
                clientId,
                interactionId,
                "balances",
                enforced.decision().grantedScope(),
                now
        );
        if (balances.isEmpty()) {
            throw new AispAccountNotFoundException("Account balances not found for account: " + accountId);
        }
        return new EnforcedBalanceResult(enforced.decision(), balances, enforced.auditEntry(), enforced.consentVersion());
    }

    @Override
    public RevocationResult revokeConsent(
            String consentId,
            Long expectedVersion,
            ConsentTokenContext tokenContext,
            String interactionId
    ) {
        Instant now = clock.instant();
        String clientId = tokenContext == null ? null : tokenContext.clientId();
        String trimmedConsentId = trimOrNull(consentId);

        validateTokenPreconditions(trimmedConsentId, clientId, interactionId, "revoke", tokenContext, now);
        if (trimmedConsentId == null) {
            throw deny(null, clientId, interactionId, "revoke", null,
                    "INVALID_SCOPE_REQUEST", "Consent ID is required for revocation", now);
        }
        validateTokenConsentBinding(trimmedConsentId, clientId, interactionId, "revoke", tokenContext, now);

        ReentrantLock stripeLock = lockFor(trimmedConsentId);
        stripeLock.lock();
        try {
            Consent consent = findConsentWithRecovery(
                    trimmedConsentId, clientId, interactionId, "revoke", now).orElse(null);
            if (consent == null) {
                throw deny(trimmedConsentId, clientId, interactionId, "revoke", null,
                        "CONSENT_NOT_FOUND", "Consent not found: " + trimmedConsentId, now);
            }
            String grantedScope = consent.scope().asOAuthScope();
            if (consent.status() == ConsentStatus.REVOKED) {
                throw deny(trimmedConsentId, clientId, interactionId, "revoke", grantedScope,
                        "CONSENT_REVOKED", "Consent has already been revoked", now);
            }
            if (expectedVersion != null && consent.version() != expectedVersion) {
                throw denyConflict(trimmedConsentId, clientId, interactionId, "revoke", grantedScope,
                        "CONSENT_VERSION_CONFLICT",
                        "Stale consent version for revocation: expected " + expectedVersion + " but current is " + consent.version(),
                        expectedVersion, consent.version(), now);
            }

            Consent revoked = consent.revoke(now);
            if (!compareAndSetWithRecovery(revoked, consent.version(), trimmedConsentId, clientId,
                    interactionId, "revoke", grantedScope, now)) {
                long actualVersion = findConsentWithRecovery(
                        trimmedConsentId, clientId, interactionId, "revoke", now)
                        .map(Consent::version)
                        .orElse(consent.version());
                throw denyConflict(trimmedConsentId, clientId, interactionId, "revoke", grantedScope,
                        "CONSENT_CONCURRENCY_CONFLICT",
                        "Concurrent consent modification detected during revocation",
                        consent.version(), actualVersion, now);
            }

            String auditId = "aud-scope-" + UUID.randomUUID();
            ConsentScopeAuditEntry entry = appendAuditWithRecovery(
                    auditId,
                    trimmedConsentId,
                    clientId,
                    interactionId,
                    ConsentScopeEnforcementDecision.Outcome.GRANTED,
                    "CONSENT_REVOKED_ATOMIC",
                    "revoke",
                    grantedScope,
                    now
            );
            return new RevocationResult(trimmedConsentId, revoked.status(), revoked.version(), entry);
        } finally {
            stripeLock.unlock();
        }
    }

    @Override
    public List<ConsentScopeAuditEntry> getAuditTrail(String consentId) {
        return auditPort.findByConsentId(consentId);
    }

    @Override
    public boolean verifyAuditIntegrity() {
        return auditPort.verifyChainIntegrity();
    }

    @Override
    public DownstreamRecoveryStatus getRecoveryStatus(String dependencyName) {
        DependencyCircuitBreaker breaker = dependencyName == null ? null : circuitBreakers.get(dependencyName.trim());
        if (breaker == null) {
            throw new IllegalArgumentException("Unknown recovery dependency: " + dependencyName);
        }
        return breaker.snapshot(dependencyName.trim(), recoveryPolicy);
    }

    @Override
    public List<DownstreamRecoveryStatus> getAllRecoveryStatuses() {
        return List.of(
                getRecoveryStatus(DEP_CONSENT_REPOSITORY),
                getRecoveryStatus(DEP_AISP_DATA_PORT),
                getRecoveryStatus(DEP_CONSENT_AUDIT_PORT)
        );
    }

    private Optional<Consent> findConsentWithRecovery(
            String consentId,
            String clientId,
            String interactionId,
            String requestedScope,
            Instant now
    ) {
        return executeWithRecovery(
                DEP_CONSENT_REPOSITORY,
                () -> consentRepository.findById(consentId),
                consentId,
                clientId,
                interactionId,
                requestedScope,
                null,
                now
        );
    }

    private boolean compareAndSetWithRecovery(
            Consent updated,
            long expectedVersion,
            String consentId,
            String clientId,
            String interactionId,
            String requestedScope,
            String grantedScope,
            Instant now
    ) {
        return executeWithRecovery(
                DEP_CONSENT_REPOSITORY,
                () -> consentRepository.compareAndSet(updated, expectedVersion),
                consentId,
                clientId,
                interactionId,
                requestedScope,
                grantedScope,
                now
        );
    }

    private ConsentScopeAuditEntry appendAuditWithRecovery(
            String auditId,
            String consentId,
            String clientId,
            String interactionId,
            ConsentScopeEnforcementDecision.Outcome outcome,
            String reasonCode,
            String requestedScope,
            String grantedScope,
            Instant recordedAt
    ) {
        DependencyCircuitBreaker breaker = circuitBreakers.get(DEP_CONSENT_AUDIT_PORT);
        Instant now = clock.instant();
        Permit permit = breaker.acquire(now, recoveryPolicy);
        if (!permit.allowed()) {
            throw new ConsentScopeRecoveryUnavailableException(
                    "AUDIT_PERSISTENCE_UNAVAILABLE",
                    "Compliance audit trail circuit breaker is open; failing closed without unaudited outcome",
                    "",
                    "",
                    DEP_CONSENT_AUDIT_PORT,
                    0,
                    permit.rejectedState(),
                    permit.retryAfterSeconds()
            );
        }

        int attempts = 0;
        TransientDownstreamFailureException lastFailure = null;
        for (int attempt = 1; attempt <= permit.maxAttempts(); attempt++) {
            attempts = attempt;
            try {
                ConsentScopeAuditEntry entry = auditPort.append(
                        auditId,
                        consentId,
                        clientId,
                        interactionId,
                        outcome,
                        reasonCode,
                        requestedScope,
                        grantedScope,
                        recordedAt
                );
                breaker.onSuccess(permit.halfOpen(), attempt > 1);
                return entry;
            } catch (TransientDownstreamFailureException ex) {
                lastFailure = ex;
            } catch (RuntimeException ex) {
                breaker.onNonTransientOutcome(permit.halfOpen());
                throw ex;
            }
        }
        FailureSnapshot failure = breaker.onExhaustedTransientFailure(permit.halfOpen(), clock.instant(), recoveryPolicy);
        throw new ConsentScopeRecoveryUnavailableException(
                "AUDIT_PERSISTENCE_UNAVAILABLE",
                "Compliance audit trail persistence failed after " + attempts + " attempts: " + lastFailure.getMessage(),
                "",
                "",
                DEP_CONSENT_AUDIT_PORT,
                attempts,
                failure.state(),
                failure.retryAfterSeconds()
        );
    }

    private <T> T executeWithRecovery(
            String dependencyName,
            Supplier<T> action,
            String consentId,
            String clientId,
            String interactionId,
            String requestedScope,
            String grantedScope,
            Instant now
    ) {
        DependencyCircuitBreaker breaker = circuitBreakers.get(dependencyName);
        Permit permit = breaker.acquire(now, recoveryPolicy);
        if (!permit.allowed()) {
            throw denyUnavailable(
                    consentId,
                    clientId,
                    interactionId,
                    requestedScope,
                    grantedScope,
                    "CIRCUIT_BREAKER_OPEN",
                    "Downstream dependency " + dependencyName + " circuit breaker is open; failing closed",
                    dependencyName,
                    0,
                    permit.rejectedState(),
                    permit.retryAfterSeconds(),
                    now
            );
        }

        int attempts = 0;
        TransientDownstreamFailureException lastFailure = null;
        for (int attempt = 1; attempt <= permit.maxAttempts(); attempt++) {
            attempts = attempt;
            try {
                T result = action.get();
                breaker.onSuccess(permit.halfOpen(), attempt > 1);
                return result;
            } catch (TransientDownstreamFailureException ex) {
                lastFailure = ex;
            } catch (RuntimeException ex) {
                breaker.onNonTransientOutcome(permit.halfOpen());
                throw ex;
            }
        }
        FailureSnapshot failure = breaker.onExhaustedTransientFailure(permit.halfOpen(), clock.instant(), recoveryPolicy);
        throw denyUnavailable(
                consentId,
                clientId,
                interactionId,
                requestedScope,
                grantedScope,
                "DOWNSTREAM_RECOVERY_EXHAUSTED",
                "Downstream dependency " + dependencyName + " failed after " + attempts + " attempts: "
                        + lastFailure.getMessage(),
                dependencyName,
                attempts,
                failure.state(),
                failure.retryAfterSeconds(),
                now
        );
    }

    private void validateTokenPreconditions(
            String trimmedConsentId,
            String clientId,
            String interactionId,
            String requestedScope,
            ConsentTokenContext tokenContext,
            Instant now
    ) {
        if (tokenContext == null || !tokenContext.authenticated()) {
            throw deny(trimmedConsentId, clientId, interactionId, requestedScope, null,
                    "TOKEN_UNAUTHENTICATED", "Authenticated OAuth2 token is required", now);
        }
        if (!tokenContext.clientBound()) {
            throw deny(trimmedConsentId, clientId, interactionId, requestedScope, null,
                    "TOKEN_NOT_CLIENT_BOUND", "Sender-constrained token binding (mTLS/DPoP) is required", now);
        }
        if (tokenContext.isExpiredAt(now)) {
            throw deny(trimmedConsentId, clientId, interactionId, requestedScope, null,
                    "TOKEN_EXPIRED", "Access token has expired", now);
        }
    }

    private void validateTokenConsentBinding(
            String trimmedConsentId,
            String clientId,
            String interactionId,
            String requestedScope,
            ConsentTokenContext tokenContext,
            Instant now
    ) {
        if (tokenContext.boundConsentId() == null || !trimmedConsentId.equals(tokenContext.boundConsentId().trim())) {
            throw deny(trimmedConsentId, clientId, interactionId, requestedScope, null,
                    "TOKEN_CONSENT_MISMATCH", "Access token consent_id claim does not match target consent", now);
        }
    }

    private ReentrantLock lockFor(String consentId) {
        return consentLocks[Math.floorMod(consentId.hashCode(), LOCK_STRIPES)];
    }

    private ConsentScopeEnforcementException deny(
            String consentId,
            String clientId,
            String interactionId,
            String requestedScope,
            String grantedScope,
            String reasonCode,
            String message,
            Instant now
    ) {
        String auditId = "aud-scope-" + UUID.randomUUID();
        ConsentScopeAuditEntry entry = appendAuditWithRecovery(
                auditId,
                consentId,
                clientId,
                interactionId,
                ConsentScopeEnforcementDecision.Outcome.DENIED,
                reasonCode,
                requestedScope,
                grantedScope,
                now
        );
        return new ConsentScopeEnforcementException(reasonCode, message, auditId, entry.entryHash());
    }

    private ConsentScopeConcurrencyConflictException denyConflict(
            String consentId,
            String clientId,
            String interactionId,
            String requestedScope,
            String grantedScope,
            String reasonCode,
            String message,
            long expectedVersion,
            long actualVersion,
            Instant now
    ) {
        String auditId = "aud-scope-" + UUID.randomUUID();
        ConsentScopeAuditEntry entry = appendAuditWithRecovery(
                auditId,
                consentId,
                clientId,
                interactionId,
                ConsentScopeEnforcementDecision.Outcome.DENIED,
                reasonCode,
                requestedScope,
                grantedScope,
                now
        );
        return new ConsentScopeConcurrencyConflictException(
                reasonCode, message, auditId, entry.entryHash(), expectedVersion, actualVersion);
    }

    private ConsentScopeRecoveryUnavailableException denyUnavailable(
            String consentId,
            String clientId,
            String interactionId,
            String requestedScope,
            String grantedScope,
            String reasonCode,
            String message,
            String dependencyName,
            int attemptsExecuted,
            RecoveryCircuitState circuitState,
            long retryAfterSeconds,
            Instant now
    ) {
        String auditId = "aud-scope-" + UUID.randomUUID();
        ConsentScopeAuditEntry entry = appendAuditWithRecovery(
                auditId,
                consentId,
                clientId,
                interactionId,
                ConsentScopeEnforcementDecision.Outcome.DENIED,
                reasonCode,
                requestedScope,
                grantedScope,
                now
        );
        return new ConsentScopeRecoveryUnavailableException(
                reasonCode,
                message,
                auditId,
                entry.entryHash(),
                dependencyName,
                attemptsExecuted,
                circuitState,
                retryAfterSeconds
        );
    }

    private static String trimOrNull(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return value.trim();
    }

    private record Permit(
            boolean allowed,
            boolean halfOpen,
            int maxAttempts,
            RecoveryCircuitState rejectedState,
            long retryAfterSeconds
    ) {
        static Permit allowed(boolean halfOpen, int maxAttempts) {
            return new Permit(true, halfOpen, maxAttempts, RecoveryCircuitState.CLOSED, 1L);
        }

        static Permit rejected(RecoveryCircuitState state, long retryAfterSeconds) {
            return new Permit(false, false, 0, state, Math.max(1L, retryAfterSeconds));
        }
    }

    private record FailureSnapshot(RecoveryCircuitState state, long retryAfterSeconds) {
    }

    private static final class DependencyCircuitBreaker {
        private RecoveryCircuitState state = RecoveryCircuitState.CLOSED;
        private int consecutiveFailures = 0;
        private int activeHalfOpenProbes = 0;
        private long totalRecoveredCalls = 0L;
        private long totalFailedClosedCalls = 0L;
        private Instant circuitOpenedAt = null;

        synchronized Permit acquire(Instant now, ConsentRecoveryPolicy policy) {
            if (state == RecoveryCircuitState.OPEN) {
                Instant nextProbeAt = circuitOpenedAt.plus(policy.circuitOpenDuration());
                if (now.isBefore(nextProbeAt)) {
                    totalFailedClosedCalls++;
                    long remaining = Math.max(1L, Duration.between(now, nextProbeAt).toSeconds());
                    return Permit.rejected(RecoveryCircuitState.OPEN, remaining);
                }
                state = RecoveryCircuitState.HALF_OPEN;
                activeHalfOpenProbes = 1;
                return Permit.allowed(true, 1);
            }
            if (state == RecoveryCircuitState.HALF_OPEN) {
                if (activeHalfOpenProbes >= policy.halfOpenMaxProbes()) {
                    totalFailedClosedCalls++;
                    return Permit.rejected(
                            RecoveryCircuitState.HALF_OPEN,
                            Math.max(1L, policy.circuitOpenDuration().toSeconds())
                    );
                }
                activeHalfOpenProbes++;
                return Permit.allowed(true, 1);
            }
            return Permit.allowed(false, policy.maxAttempts());
        }

        synchronized void onSuccess(boolean wasHalfOpen, boolean recoveredFromRetry) {
            if (wasHalfOpen) {
                activeHalfOpenProbes = Math.max(0, activeHalfOpenProbes - 1);
            }
            state = RecoveryCircuitState.CLOSED;
            consecutiveFailures = 0;
            circuitOpenedAt = null;
            if (wasHalfOpen || recoveredFromRetry) {
                totalRecoveredCalls++;
            }
        }

        synchronized void onNonTransientOutcome(boolean wasHalfOpen) {
            if (wasHalfOpen) {
                activeHalfOpenProbes = Math.max(0, activeHalfOpenProbes - 1);
                if (state == RecoveryCircuitState.HALF_OPEN) {
                    state = RecoveryCircuitState.CLOSED;
                    consecutiveFailures = 0;
                    circuitOpenedAt = null;
                }
            }
        }

        synchronized FailureSnapshot onExhaustedTransientFailure(
                boolean wasHalfOpen,
                Instant now,
                ConsentRecoveryPolicy policy
        ) {
            if (wasHalfOpen) {
                activeHalfOpenProbes = Math.max(0, activeHalfOpenProbes - 1);
            }
            consecutiveFailures++;
            totalFailedClosedCalls++;
            if (wasHalfOpen || consecutiveFailures >= policy.circuitFailureThreshold()) {
                state = RecoveryCircuitState.OPEN;
                circuitOpenedAt = now;
            }
            long retryAfter = Math.max(1L, policy.circuitOpenDuration().toSeconds());
            return new FailureSnapshot(state, retryAfter);
        }

        synchronized DownstreamRecoveryStatus snapshot(String dependencyName, ConsentRecoveryPolicy policy) {
            Instant nextProbe = circuitOpenedAt == null
                    ? null
                    : circuitOpenedAt.plus(policy.circuitOpenDuration());
            return new DownstreamRecoveryStatus(
                    dependencyName,
                    state,
                    consecutiveFailures,
                    totalRecoveredCalls,
                    totalFailedClosedCalls,
                    circuitOpenedAt,
                    nextProbe
            );
        }
    }
}
