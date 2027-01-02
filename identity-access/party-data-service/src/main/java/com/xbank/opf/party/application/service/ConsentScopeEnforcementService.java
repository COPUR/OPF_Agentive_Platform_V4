package com.xbank.opf.party.application.service;

import com.xbank.opf.party.application.port.in.EnforceConsentScopeUseCase;
import com.xbank.opf.party.domain.model.AispAccountNotFoundException;
import com.xbank.opf.party.domain.model.AispBalance;
import com.xbank.opf.party.domain.model.Consent;
import com.xbank.opf.party.domain.model.ConsentEnforcementFailureCategory;
import com.xbank.opf.party.domain.model.ConsentObservabilityDisabledException;
import com.xbank.opf.party.domain.model.ConsentObservabilitySnapshot;
import com.xbank.opf.party.domain.model.ConsentScope;
import com.xbank.opf.party.domain.model.ConsentScopeAuditEntry;
import com.xbank.opf.party.domain.model.ConsentScopeConcurrencyConflictException;
import com.xbank.opf.party.domain.model.ConsentScopeEnforcementDecision;
import com.xbank.opf.party.domain.model.ConsentScopeEnforcementException;
import com.xbank.opf.party.domain.model.ConsentScopeTelemetryEvent;
import com.xbank.opf.party.domain.model.ConsentStatus;
import com.xbank.opf.party.domain.model.ConsentTokenContext;
import com.xbank.opf.party.domain.model.InvalidConsentScopeException;
import com.xbank.opf.party.domain.port.out.AispDataPort;
import com.xbank.opf.party.domain.port.out.ConsentRepositoryPort;
import com.xbank.opf.party.domain.port.out.ConsentScopeAuditPort;
import com.xbank.opf.party.domain.port.out.ConsentScopeObservabilityPort;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Single-domain hexagonal application service validating Open Finance consent scopes fail-closed,
 * serializing per-consent critical sections with bounded striped locks and optimistic CAS versioning,
 * appending every transition into a tamper-evident hash-chained audit trail, and emitting bounded
 * operational observability telemetry with fail-safe sink isolation (OPF-134, OPF-139, OPF-147).
 */
public class ConsentScopeEnforcementService implements EnforceConsentScopeUseCase {

    private static final int LOCK_STRIPES = 64;
    private static final int DEFAULT_MAX_RECENT_FAILURES = 50;
    private static final int HARD_MAX_RECENT_FAILURES = 500;
    private static final double DEFAULT_ALERT_DENIAL_RATE = 0.25d;
    private static final int DEFAULT_MIN_ALERT_SAMPLES = 4;

    private final ConsentRepositoryPort consentRepository;
    private final AispDataPort aispDataPort;
    private final ConsentScopeAuditPort auditPort;
    private final ConsentScopeObservabilityPort observabilityPort;
    private final Clock clock;
    private final boolean observabilityEnabled;
    private final int maxRecentFailures;
    private final double alertDenialRateThreshold;
    private final int minAlertSamples;
    private final ReentrantLock[] consentLocks;
    private final AtomicLong sinkFailureCount = new AtomicLong();

    public ConsentScopeEnforcementService(
            ConsentRepositoryPort consentRepository,
            AispDataPort aispDataPort,
            ConsentScopeAuditPort auditPort,
            Clock clock
    ) {
        this(
                consentRepository,
                aispDataPort,
                auditPort,
                ConsentScopeObservabilityPort.noop(),
                clock,
                true,
                DEFAULT_MAX_RECENT_FAILURES,
                DEFAULT_ALERT_DENIAL_RATE,
                DEFAULT_MIN_ALERT_SAMPLES
        );
    }

    public ConsentScopeEnforcementService(
            ConsentRepositoryPort consentRepository,
            AispDataPort aispDataPort,
            ConsentScopeAuditPort auditPort,
            ConsentScopeObservabilityPort observabilityPort,
            Clock clock
    ) {
        this(
                consentRepository,
                aispDataPort,
                auditPort,
                observabilityPort,
                clock,
                true,
                DEFAULT_MAX_RECENT_FAILURES,
                DEFAULT_ALERT_DENIAL_RATE,
                DEFAULT_MIN_ALERT_SAMPLES
        );
    }

    public ConsentScopeEnforcementService(
            ConsentRepositoryPort consentRepository,
            AispDataPort aispDataPort,
            ConsentScopeAuditPort auditPort,
            ConsentScopeObservabilityPort observabilityPort,
            Clock clock,
            boolean observabilityEnabled,
            int maxRecentFailures,
            double alertDenialRateThreshold,
            int minAlertSamples
    ) {
        this.consentRepository = Objects.requireNonNull(consentRepository, "consentRepository is required");
        this.aispDataPort = Objects.requireNonNull(aispDataPort, "aispDataPort is required");
        this.auditPort = Objects.requireNonNull(auditPort, "auditPort is required");
        this.observabilityPort = Objects.requireNonNull(observabilityPort, "observabilityPort is required");
        this.clock = Objects.requireNonNull(clock, "clock is required");
        if (maxRecentFailures < 1 || maxRecentFailures > HARD_MAX_RECENT_FAILURES) {
            throw new IllegalArgumentException(
                    "maxRecentFailures must be between 1 and " + HARD_MAX_RECENT_FAILURES);
        }
        if (Double.isNaN(alertDenialRateThreshold)
                || alertDenialRateThreshold < 0.0d
                || alertDenialRateThreshold > 1.0d) {
            throw new IllegalArgumentException("alertDenialRateThreshold must be between 0.0 and 1.0");
        }
        if (minAlertSamples < 1) {
            throw new IllegalArgumentException("minAlertSamples must be >= 1");
        }
        this.observabilityEnabled = observabilityEnabled;
        this.maxRecentFailures = maxRecentFailures;
        this.alertDenialRateThreshold = alertDenialRateThreshold;
        this.minAlertSamples = minAlertSamples;
        this.consentLocks = new ReentrantLock[LOCK_STRIPES];
        for (int i = 0; i < LOCK_STRIPES; i++) {
            this.consentLocks[i] = new ReentrantLock();
        }
    }

    @Override
    public EnforcedScopeResult enforceScope(
            String consentId,
            String requestedScope,
            ConsentTokenContext tokenContext,
            String interactionId,
            Long expectedVersion,
            String traceparent
    ) {
        long startNanos = System.nanoTime();
        Instant now = clock.instant();
        String normalizedTraceparent = ConsentScopeTelemetryEvent.normalizeOrGenerateTraceparent(traceparent);
        String clientId = tokenContext == null ? null : tokenContext.clientId();
        String trimmedConsentId = trimOrNull(consentId);
        String trimmedScope = trimOrNull(requestedScope);

        validateTokenPreconditions(
                "ENFORCE_SCOPE", trimmedConsentId, clientId, interactionId, trimmedScope,
                tokenContext, normalizedTraceparent, startNanos, now);
        if (trimmedConsentId == null || trimmedScope == null) {
            throw deny("ENFORCE_SCOPE", trimmedConsentId, clientId, interactionId, trimmedScope, null,
                    "INVALID_SCOPE_REQUEST", "Consent ID and requested scope are required",
                    normalizedTraceparent, startNanos, now);
        }
        validateTokenConsentBinding(
                "ENFORCE_SCOPE", trimmedConsentId, clientId, interactionId, trimmedScope,
                tokenContext, normalizedTraceparent, startNanos, now);

        ConsentScope parsedRequested;
        try {
            parsedRequested = ConsentScope.parseRequired(trimmedScope);
        } catch (InvalidConsentScopeException ex) {
            throw deny("ENFORCE_SCOPE", trimmedConsentId, clientId, interactionId, trimmedScope, null,
                    "INVALID_SCOPE_REQUEST", ex.getMessage(), normalizedTraceparent, startNanos, now);
        }

        ReentrantLock stripeLock = lockFor(trimmedConsentId);
        stripeLock.lock();
        try {
            Consent consent = consentRepository.findById(trimmedConsentId).orElse(null);
            if (consent == null) {
                throw deny("ENFORCE_SCOPE", trimmedConsentId, clientId, interactionId, trimmedScope, null,
                        "CONSENT_NOT_FOUND", "Consent not found: " + trimmedConsentId,
                        normalizedTraceparent, startNanos, now);
            }

            Consent refreshed = consent.expireIfNeeded(now);
            if (!refreshed.equals(consent) && !consentRepository.compareAndSet(refreshed, consent.version())) {
                long actualVersion = consentRepository.findById(trimmedConsentId)
                        .map(Consent::version)
                        .orElse(consent.version());
                throw denyConflict("ENFORCE_SCOPE", trimmedConsentId, clientId, interactionId, trimmedScope,
                        consent.scope().asOAuthScope(), "CONSENT_CONCURRENCY_CONFLICT",
                        "Concurrent consent state modification detected during expiry evaluation",
                        consent.version(), actualVersion, normalizedTraceparent, startNanos, now);
            }

            String grantedScope = refreshed.scope().asOAuthScope();
            if (expectedVersion != null && refreshed.version() != expectedVersion) {
                throw denyConflict("ENFORCE_SCOPE", trimmedConsentId, clientId, interactionId, trimmedScope,
                        grantedScope, "CONSENT_VERSION_CONFLICT",
                        "Stale consent version: expected " + expectedVersion + " but current is " + refreshed.version(),
                        expectedVersion, refreshed.version(), normalizedTraceparent, startNanos, now);
            }

            if (refreshed.status() == ConsentStatus.EXPIRED) {
                throw deny("ENFORCE_SCOPE", trimmedConsentId, clientId, interactionId, trimmedScope, grantedScope,
                        "CONSENT_EXPIRED", "Consent has expired; re-authentication is required",
                        normalizedTraceparent, startNanos, now);
            }
            if (refreshed.status() == ConsentStatus.REVOKED) {
                throw deny("ENFORCE_SCOPE", trimmedConsentId, clientId, interactionId, trimmedScope, grantedScope,
                        "CONSENT_REVOKED", "Consent has been revoked",
                        normalizedTraceparent, startNanos, now);
            }
            if (refreshed.status() != ConsentStatus.AUTHORISED) {
                throw deny("ENFORCE_SCOPE", trimmedConsentId, clientId, interactionId, trimmedScope, grantedScope,
                        "CONSENT_NOT_AUTHORISED", "Consent is not authorised",
                        normalizedTraceparent, startNanos, now);
            }
            if (!refreshed.scope().includes(parsedRequested)) {
                throw deny("ENFORCE_SCOPE", trimmedConsentId, clientId, interactionId, trimmedScope, grantedScope,
                        "CONSENT_SCOPE_INSUFFICIENT", "Requested scope exceeds authorised consent scope",
                        normalizedTraceparent, startNanos, now);
            }
            if (!tokenContext.hasScope(trimmedScope)) {
                throw deny("ENFORCE_SCOPE", trimmedConsentId, clientId, interactionId, trimmedScope, grantedScope,
                        "TOKEN_SCOPE_INSUFFICIENT", "Access token does not include requested scope",
                        normalizedTraceparent, startNanos, now);
            }

            String auditId = "aud-scope-" + UUID.randomUUID();
            ConsentScopeAuditEntry entry = auditPort.append(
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
            emitTelemetry(
                    "ENFORCE_SCOPE",
                    trimmedConsentId,
                    clientId,
                    interactionId,
                    normalizedTraceparent,
                    ConsentScopeEnforcementDecision.Outcome.GRANTED,
                    "CONSENT_SCOPE_GRANTED",
                    elapsedMicros(startNanos),
                    auditId,
                    entry.entryHash(),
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
            Long expectedVersion,
            String traceparent
    ) {
        long startNanos = System.nanoTime();
        String normalizedTraceparent = ConsentScopeTelemetryEvent.normalizeOrGenerateTraceparent(traceparent);
        EnforcedScopeResult enforced = enforceScope(
                consentId, "balances", tokenContext, interactionId, expectedVersion, normalizedTraceparent);
        List<AispBalance> balances = aispDataPort.findBalances(accountId, 50);
        if (balances.isEmpty()) {
            emitTelemetry(
                    "ENFORCE_BALANCES",
                    trimOrNull(consentId),
                    tokenContext == null ? null : tokenContext.clientId(),
                    interactionId,
                    normalizedTraceparent,
                    ConsentScopeEnforcementDecision.Outcome.DENIED,
                    "ACCOUNT_NOT_FOUND",
                    elapsedMicros(startNanos),
                    enforced.auditEntry().auditId(),
                    enforced.auditEntry().entryHash(),
                    clock.instant()
            );
            throw new AispAccountNotFoundException("Account balances not found for account: " + accountId);
        }
        return new EnforcedBalanceResult(enforced.decision(), balances, enforced.auditEntry(), enforced.consentVersion());
    }

    @Override
    public RevocationResult revokeConsent(
            String consentId,
            Long expectedVersion,
            ConsentTokenContext tokenContext,
            String interactionId,
            String traceparent
    ) {
        long startNanos = System.nanoTime();
        Instant now = clock.instant();
        String normalizedTraceparent = ConsentScopeTelemetryEvent.normalizeOrGenerateTraceparent(traceparent);
        String clientId = tokenContext == null ? null : tokenContext.clientId();
        String trimmedConsentId = trimOrNull(consentId);

        validateTokenPreconditions(
                "REVOKE_CONSENT", trimmedConsentId, clientId, interactionId, "revoke",
                tokenContext, normalizedTraceparent, startNanos, now);
        if (trimmedConsentId == null) {
            throw deny("REVOKE_CONSENT", null, clientId, interactionId, "revoke", null,
                    "INVALID_SCOPE_REQUEST", "Consent ID is required for revocation",
                    normalizedTraceparent, startNanos, now);
        }
        validateTokenConsentBinding(
                "REVOKE_CONSENT", trimmedConsentId, clientId, interactionId, "revoke",
                tokenContext, normalizedTraceparent, startNanos, now);

        ReentrantLock stripeLock = lockFor(trimmedConsentId);
        stripeLock.lock();
        try {
            Consent consent = consentRepository.findById(trimmedConsentId).orElse(null);
            if (consent == null) {
                throw deny("REVOKE_CONSENT", trimmedConsentId, clientId, interactionId, "revoke", null,
                        "CONSENT_NOT_FOUND", "Consent not found: " + trimmedConsentId,
                        normalizedTraceparent, startNanos, now);
            }
            String grantedScope = consent.scope().asOAuthScope();
            if (consent.status() == ConsentStatus.REVOKED) {
                throw deny("REVOKE_CONSENT", trimmedConsentId, clientId, interactionId, "revoke", grantedScope,
                        "CONSENT_REVOKED", "Consent has already been revoked",
                        normalizedTraceparent, startNanos, now);
            }
            if (expectedVersion != null && consent.version() != expectedVersion) {
                throw denyConflict("REVOKE_CONSENT", trimmedConsentId, clientId, interactionId, "revoke", grantedScope,
                        "CONSENT_VERSION_CONFLICT",
                        "Stale consent version for revocation: expected " + expectedVersion + " but current is " + consent.version(),
                        expectedVersion, consent.version(), normalizedTraceparent, startNanos, now);
            }

            Consent revoked = consent.revoke(now);
            if (!consentRepository.compareAndSet(revoked, consent.version())) {
                long actualVersion = consentRepository.findById(trimmedConsentId)
                        .map(Consent::version)
                        .orElse(consent.version());
                throw denyConflict("REVOKE_CONSENT", trimmedConsentId, clientId, interactionId, "revoke", grantedScope,
                        "CONSENT_CONCURRENCY_CONFLICT",
                        "Concurrent consent modification detected during revocation",
                        consent.version(), actualVersion, normalizedTraceparent, startNanos, now);
            }

            String auditId = "aud-scope-" + UUID.randomUUID();
            ConsentScopeAuditEntry entry = auditPort.append(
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
            emitTelemetry(
                    "REVOKE_CONSENT",
                    trimmedConsentId,
                    clientId,
                    interactionId,
                    normalizedTraceparent,
                    ConsentScopeEnforcementDecision.Outcome.GRANTED,
                    "CONSENT_REVOKED_ATOMIC",
                    elapsedMicros(startNanos),
                    auditId,
                    entry.entryHash(),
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
    public ConsentObservabilitySnapshot getObservabilityDiagnostics() {
        if (!observabilityEnabled) {
            throw new ConsentObservabilityDisabledException("Consent scope observability diagnostics are disabled");
        }
        boolean chainVerified = auditPort.verifyChainIntegrity();
        return observabilityPort.snapshot(
                maxRecentFailures,
                chainVerified,
                alertDenialRateThreshold,
                minAlertSamples,
                sinkFailureCount.get(),
                clock.instant()
        );
    }

    @Override
    public List<ConsentScopeTelemetryEvent> getRecentFailures(String consentId, int maxItems) {
        if (!observabilityEnabled) {
            throw new ConsentObservabilityDisabledException("Consent scope observability diagnostics are disabled");
        }
        String trimmedConsentId = trimOrNull(consentId);
        if (trimmedConsentId == null) {
            throw new IllegalArgumentException("consentId is required");
        }
        if (maxItems < 1 || maxItems > maxRecentFailures) {
            throw new IllegalArgumentException("limit must be between 1 and " + maxRecentFailures);
        }
        return observabilityPort.recentFailuresForConsent(trimmedConsentId, maxItems);
    }

    private void validateTokenPreconditions(
            String operation,
            String trimmedConsentId,
            String clientId,
            String interactionId,
            String requestedScope,
            ConsentTokenContext tokenContext,
            String traceparent,
            long startNanos,
            Instant now
    ) {
        if (tokenContext == null || !tokenContext.authenticated()) {
            throw deny(operation, trimmedConsentId, clientId, interactionId, requestedScope, null,
                    "TOKEN_UNAUTHENTICATED", "Authenticated OAuth2 token is required",
                    traceparent, startNanos, now);
        }
        if (!tokenContext.clientBound()) {
            throw deny(operation, trimmedConsentId, clientId, interactionId, requestedScope, null,
                    "TOKEN_NOT_CLIENT_BOUND", "Sender-constrained token binding (mTLS/DPoP) is required",
                    traceparent, startNanos, now);
        }
        if (tokenContext.isExpiredAt(now)) {
            throw deny(operation, trimmedConsentId, clientId, interactionId, requestedScope, null,
                    "TOKEN_EXPIRED", "Access token has expired",
                    traceparent, startNanos, now);
        }
    }

    private void validateTokenConsentBinding(
            String operation,
            String trimmedConsentId,
            String clientId,
            String interactionId,
            String requestedScope,
            ConsentTokenContext tokenContext,
            String traceparent,
            long startNanos,
            Instant now
    ) {
        if (tokenContext.boundConsentId() == null || !trimmedConsentId.equals(tokenContext.boundConsentId().trim())) {
            throw deny(operation, trimmedConsentId, clientId, interactionId, requestedScope, null,
                    "TOKEN_CONSENT_MISMATCH", "Access token consent_id claim does not match target consent",
                    traceparent, startNanos, now);
        }
    }

    private ReentrantLock lockFor(String consentId) {
        return consentLocks[Math.floorMod(consentId.hashCode(), LOCK_STRIPES)];
    }

    private ConsentScopeEnforcementException deny(
            String operation,
            String consentId,
            String clientId,
            String interactionId,
            String requestedScope,
            String grantedScope,
            String reasonCode,
            String message,
            String traceparent,
            long startNanos,
            Instant now
    ) {
        String auditId = "aud-scope-" + UUID.randomUUID();
        ConsentScopeAuditEntry entry = auditPort.append(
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
        emitTelemetry(
                operation,
                consentId,
                clientId,
                interactionId,
                traceparent,
                ConsentScopeEnforcementDecision.Outcome.DENIED,
                reasonCode,
                elapsedMicros(startNanos),
                auditId,
                entry.entryHash(),
                now
        );
        return new ConsentScopeEnforcementException(reasonCode, message, auditId, entry.entryHash(), traceparent);
    }

    private ConsentScopeConcurrencyConflictException denyConflict(
            String operation,
            String consentId,
            String clientId,
            String interactionId,
            String requestedScope,
            String grantedScope,
            String reasonCode,
            String message,
            long expectedVersion,
            long actualVersion,
            String traceparent,
            long startNanos,
            Instant now
    ) {
        String auditId = "aud-scope-" + UUID.randomUUID();
        ConsentScopeAuditEntry entry = auditPort.append(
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
        emitTelemetry(
                operation,
                consentId,
                clientId,
                interactionId,
                traceparent,
                ConsentScopeEnforcementDecision.Outcome.DENIED,
                reasonCode,
                elapsedMicros(startNanos),
                auditId,
                entry.entryHash(),
                now
        );
        return new ConsentScopeConcurrencyConflictException(
                reasonCode, message, auditId, entry.entryHash(), expectedVersion, actualVersion, traceparent);
    }

    private void emitTelemetry(
            String operation,
            String consentId,
            String clientId,
            String interactionId,
            String traceparent,
            ConsentScopeEnforcementDecision.Outcome outcome,
            String reasonCode,
            long latencyMicros,
            String auditId,
            String auditHash,
            Instant recordedAt
    ) {
        if (!observabilityEnabled) {
            return;
        }
        ConsentEnforcementFailureCategory category = ConsentEnforcementFailureCategory.classify(reasonCode);
        ConsentScopeTelemetryEvent event = new ConsentScopeTelemetryEvent(
                "tel-scope-" + UUID.randomUUID(),
                operation,
                consentId,
                clientId,
                interactionId,
                traceparent,
                "",
                outcome,
                reasonCode,
                category,
                category.retryable(),
                category.httpStatus(),
                latencyMicros,
                auditId,
                auditHash,
                recordedAt
        );
        try {
            observabilityPort.record(event);
        } catch (RuntimeException ignored) {
            // Fail-safe sink isolation: telemetry export failure must never bypass or break consent enforcement.
            sinkFailureCount.incrementAndGet();
        }
    }

    private static long elapsedMicros(long startNanos) {
        return Math.max(0L, (System.nanoTime() - startNanos) / 1_000L);
    }

    private static String trimOrNull(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return value.trim();
    }
}
