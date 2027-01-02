package com.xbank.opf.party.application.service;

import com.xbank.opf.party.application.port.in.EnforceConsentScopeUseCase;
import com.xbank.opf.party.domain.model.AispAccountNotFoundException;
import com.xbank.opf.party.domain.model.AispBalance;
import com.xbank.opf.party.domain.model.Consent;
import com.xbank.opf.party.domain.model.ConsentEnforcementFailureCategory;
import com.xbank.opf.party.domain.model.ConsentIdempotencyDisabledException;
import com.xbank.opf.party.domain.model.ConsentInputValidationDisabledException;
import com.xbank.opf.party.domain.model.ConsentInputValidationPolicy;
import com.xbank.opf.party.domain.model.ConsentInputValidationReport;
import com.xbank.opf.party.domain.model.ConsentInputValidator;
import com.xbank.opf.party.domain.model.ConsentInputViolation;
import com.xbank.opf.party.domain.model.ConsentObservabilityDisabledException;
import com.xbank.opf.party.domain.model.ConsentObservabilitySnapshot;
import com.xbank.opf.party.domain.model.ConsentScope;
import com.xbank.opf.party.domain.model.ConsentScopeAuditEntry;
import com.xbank.opf.party.domain.model.ConsentScopeConcurrencyConflictException;
import com.xbank.opf.party.domain.model.ConsentScopeEnforcementDecision;
import com.xbank.opf.party.domain.model.ConsentScopeEnforcementException;
import com.xbank.opf.party.domain.model.ConsentScopeIdempotencyConflictException;
import com.xbank.opf.party.domain.model.ConsentScopeIdempotencyRecord;
import com.xbank.opf.party.domain.model.ConsentScopeTelemetryEvent;
import com.xbank.opf.party.domain.model.ConsentStatus;
import com.xbank.opf.party.domain.model.ConsentTokenContext;
import com.xbank.opf.party.domain.model.InvalidConsentScopeException;
import com.xbank.opf.party.domain.port.out.AispDataPort;
import com.xbank.opf.party.domain.port.out.ConsentRepositoryPort;
import com.xbank.opf.party.domain.port.out.ConsentScopeAuditPort;
import com.xbank.opf.party.domain.port.out.ConsentScopeIdempotencyPort;
import com.xbank.opf.party.domain.port.out.ConsentScopeObservabilityPort;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Single-domain hexagonal application service validating Open Finance consent scopes fail-closed,
 * serializing per-consent critical sections with bounded striped locks and optimistic CAS versioning,
 * appending every transition into a tamper-evident hash-chained audit trail, emitting bounded
 * operational observability telemetry with fail-safe sink isolation, enforcing client-scoped
 * idempotency with canonical payload fingerprinting, and applying O(n) bounded input validation
 * before repository I/O (OPF-134, OPF-139, OPF-147, OPF-149, OPF-154).
 */
public class ConsentScopeEnforcementService implements EnforceConsentScopeUseCase {

    private static final int LOCK_STRIPES = 64;
    private static final int DEFAULT_MAX_RECENT_FAILURES = 50;
    private static final int HARD_MAX_RECENT_FAILURES = 500;
    private static final double DEFAULT_ALERT_DENIAL_RATE = 0.25d;
    private static final int DEFAULT_MIN_ALERT_SAMPLES = 4;
    private static final Duration DEFAULT_IDEMPOTENCY_TTL = Duration.ofHours(24);
    private static final String ANONYMOUS_CLIENT = "anonymous-client";

    private final ConsentRepositoryPort consentRepository;
    private final AispDataPort aispDataPort;
    private final ConsentScopeAuditPort auditPort;
    private final ConsentScopeObservabilityPort observabilityPort;
    private final ConsentScopeIdempotencyPort idempotencyPort;
    private final Clock clock;
    private final boolean observabilityEnabled;
    private final int maxRecentFailures;
    private final double alertDenialRateThreshold;
    private final int minAlertSamples;
    private final boolean idempotencyEnabled;
    private final Duration idempotencyTtl;
    private final boolean requireIdempotencyKeyForRevocation;
    private final ConsentInputValidationPolicy inputValidationPolicy;
    private final ConsentInputValidator inputValidator;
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
                ConsentScopeIdempotencyPort.noop(),
                clock,
                true,
                DEFAULT_MAX_RECENT_FAILURES,
                DEFAULT_ALERT_DENIAL_RATE,
                DEFAULT_MIN_ALERT_SAMPLES,
                true,
                DEFAULT_IDEMPOTENCY_TTL,
                false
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
                ConsentScopeIdempotencyPort.noop(),
                clock,
                true,
                DEFAULT_MAX_RECENT_FAILURES,
                DEFAULT_ALERT_DENIAL_RATE,
                DEFAULT_MIN_ALERT_SAMPLES,
                true,
                DEFAULT_IDEMPOTENCY_TTL,
                false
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
        this(
                consentRepository,
                aispDataPort,
                auditPort,
                observabilityPort,
                ConsentScopeIdempotencyPort.noop(),
                clock,
                observabilityEnabled,
                maxRecentFailures,
                alertDenialRateThreshold,
                minAlertSamples,
                true,
                DEFAULT_IDEMPOTENCY_TTL,
                false
        );
    }

    public ConsentScopeEnforcementService(
            ConsentRepositoryPort consentRepository,
            AispDataPort aispDataPort,
            ConsentScopeAuditPort auditPort,
            ConsentScopeObservabilityPort observabilityPort,
            ConsentScopeIdempotencyPort idempotencyPort,
            Clock clock,
            boolean observabilityEnabled,
            int maxRecentFailures,
            double alertDenialRateThreshold,
            int minAlertSamples,
            boolean idempotencyEnabled,
            Duration idempotencyTtl,
            boolean requireIdempotencyKeyForRevocation
    ) {
        this(
                consentRepository,
                aispDataPort,
                auditPort,
                observabilityPort,
                idempotencyPort,
                clock,
                observabilityEnabled,
                maxRecentFailures,
                alertDenialRateThreshold,
                minAlertSamples,
                idempotencyEnabled,
                idempotencyTtl,
                requireIdempotencyKeyForRevocation,
                ConsentInputValidationPolicy.defaults()
        );
    }

    public ConsentScopeEnforcementService(
            ConsentRepositoryPort consentRepository,
            AispDataPort aispDataPort,
            ConsentScopeAuditPort auditPort,
            ConsentScopeObservabilityPort observabilityPort,
            ConsentScopeIdempotencyPort idempotencyPort,
            Clock clock,
            boolean observabilityEnabled,
            int maxRecentFailures,
            double alertDenialRateThreshold,
            int minAlertSamples,
            boolean idempotencyEnabled,
            Duration idempotencyTtl,
            boolean requireIdempotencyKeyForRevocation,
            ConsentInputValidationPolicy inputValidationPolicy
    ) {
        this.consentRepository = Objects.requireNonNull(consentRepository, "consentRepository is required");
        this.aispDataPort = Objects.requireNonNull(aispDataPort, "aispDataPort is required");
        this.auditPort = Objects.requireNonNull(auditPort, "auditPort is required");
        this.observabilityPort = Objects.requireNonNull(observabilityPort, "observabilityPort is required");
        this.idempotencyPort = Objects.requireNonNull(idempotencyPort, "idempotencyPort is required");
        this.clock = Objects.requireNonNull(clock, "clock is required");
        this.inputValidationPolicy = Objects.requireNonNull(inputValidationPolicy, "inputValidationPolicy is required");
        this.inputValidator = new ConsentInputValidator(this.inputValidationPolicy);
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
        if (idempotencyTtl == null || idempotencyTtl.isZero() || idempotencyTtl.isNegative()) {
            throw new IllegalArgumentException("idempotencyTtl must be strictly positive");
        }
        this.observabilityEnabled = observabilityEnabled;
        this.maxRecentFailures = maxRecentFailures;
        this.alertDenialRateThreshold = alertDenialRateThreshold;
        this.minAlertSamples = minAlertSamples;
        this.idempotencyEnabled = idempotencyEnabled;
        this.idempotencyTtl = idempotencyTtl;
        this.requireIdempotencyKeyForRevocation = requireIdempotencyKeyForRevocation;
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
            String traceparent,
            String idempotencyKey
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
        validateConsentIdOrDeny(
                "ENFORCE_SCOPE", consentId, trimmedConsentId, clientId, interactionId, trimmedScope,
                true, normalizedTraceparent, startNanos, now);
        if (trimmedScope == null) {
            throw deny("ENFORCE_SCOPE", trimmedConsentId, clientId, interactionId, null, null,
                    "INVALID_SCOPE_REQUEST", "Consent ID and requested scope are required",
                    normalizedTraceparent, startNanos, now);
        }
        validateTokenConsentBinding(
                "ENFORCE_SCOPE", trimmedConsentId, clientId, interactionId, trimmedScope,
                tokenContext, normalizedTraceparent, startNanos, now);
        validateHeadersAndVersionOrDeny(
                "ENFORCE_SCOPE", trimmedConsentId, clientId, interactionId, trimmedScope,
                expectedVersion, traceparent, normalizedTraceparent, startNanos, now);

        ConsentScope parsedRequested = parseAndValidateRequestedScope(
                "ENFORCE_SCOPE", trimmedConsentId, clientId, interactionId, requestedScope, trimmedScope,
                normalizedTraceparent, startNanos, now);

        String validatedKey = validateOptionalIdempotencyKey(
                "ENFORCE_SCOPE", trimmedConsentId, clientId, interactionId, trimmedScope,
                idempotencyKey, normalizedTraceparent, startNanos, now);
        String effectiveClientId = resolveEffectiveClientId(clientId);

        ReentrantLock stripeLock = lockFor(trimmedConsentId);
        stripeLock.lock();
        try {
            if (validatedKey != null) {
                String fingerprint = ConsentScopeIdempotencyRecord.computePayloadFingerprint(
                        "ENFORCE_SCOPE", trimmedConsentId, parsedRequested.asOAuthScope(), null, expectedVersion);
                ConsentScopeIdempotencyPort.ReserveResult reserve =
                        idempotencyPort.tryReserve(effectiveClientId, validatedKey, fingerprint, now);
                if (reserve.status() == ConsentScopeIdempotencyPort.ReserveStatus.PAYLOAD_CONFLICT) {
                    throw denyIdempotencyConflict(
                            "ENFORCE_SCOPE", trimmedConsentId, clientId, interactionId, trimmedScope,
                            reserve.existingRecord() == null ? null : reserve.existingRecord().grantedScope(),
                            "IDEMPOTENCY_PAYLOAD_CONFLICT",
                            "Idempotency-Key was already used with a different consent scope enforcement request",
                            validatedKey, reserve.existingFingerprint(), fingerprint,
                            normalizedTraceparent, startNanos, now);
                }
                if (reserve.status() == ConsentScopeIdempotencyPort.ReserveStatus.IN_PROGRESS_CONFLICT) {
                    throw denyIdempotencyConflict(
                            "ENFORCE_SCOPE", trimmedConsentId, clientId, interactionId, trimmedScope, null,
                            "IDEMPOTENCY_IN_PROGRESS",
                            "An identical idempotent consent scope enforcement request is currently in progress",
                            validatedKey, fingerprint, fingerprint,
                            normalizedTraceparent, startNanos, now);
                }
                if (reserve.status() == ConsentScopeIdempotencyPort.ReserveStatus.REPLAY_MATCH) {
                    ConsentScopeIdempotencyRecord existing = reserve.existingRecord();
                    // Fail-closed live consent verification: revoked or expired consent never grants on replay.
                    Consent refreshed = validateLiveConsentForScope(
                            "ENFORCE_SCOPE", trimmedConsentId, trimmedScope, parsedRequested,
                            tokenContext, clientId, interactionId, null,
                            normalizedTraceparent, startNanos, now);
                    idempotencyPort.recordReplay(effectiveClientId, validatedKey, now);
                    String replayAuditId = "aud-scope-" + UUID.randomUUID();
                    ConsentScopeAuditEntry replayEntry = auditPort.append(
                            replayAuditId,
                            trimmedConsentId,
                            clientId,
                            interactionId,
                            ConsentScopeEnforcementDecision.Outcome.GRANTED,
                            "CONSENT_SCOPE_IDEMPOTENT_REPLAY",
                            trimmedScope,
                            refreshed.scope().asOAuthScope(),
                            now
                    );
                    ConsentScopeEnforcementDecision decision = new ConsentScopeEnforcementDecision(
                            ConsentScopeEnforcementDecision.Outcome.GRANTED,
                            "CONSENT_SCOPE_IDEMPOTENT_REPLAY",
                            trimmedConsentId,
                            existing.requestedScope(),
                            existing.grantedScope(),
                            clientId,
                            interactionId,
                            existing.createdAt()
                    );
                    emitTelemetry(
                            "ENFORCE_SCOPE",
                            trimmedConsentId,
                            clientId,
                            interactionId,
                            normalizedTraceparent,
                            ConsentScopeEnforcementDecision.Outcome.GRANTED,
                            "CONSENT_SCOPE_IDEMPOTENT_REPLAY",
                            elapsedMicros(startNanos),
                            replayAuditId,
                            replayEntry.entryHash(),
                            now
                    );
                    return new EnforcedScopeResult(
                            decision, replayEntry, existing.consentVersion(), true, validatedKey, existing.originalAuditId());
                }

                boolean committed = false;
                try {
                    Consent refreshed = validateLiveConsentForScope(
                            "ENFORCE_SCOPE", trimmedConsentId, trimmedScope, parsedRequested,
                            tokenContext, clientId, interactionId, expectedVersion,
                            normalizedTraceparent, startNanos, now);
                    String grantedScope = refreshed.scope().asOAuthScope();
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
                    ConsentScopeIdempotencyRecord record = new ConsentScopeIdempotencyRecord(
                            effectiveClientId,
                            validatedKey,
                            "ENFORCE_SCOPE",
                            trimmedConsentId,
                            trimmedScope,
                            grantedScope,
                            null,
                            expectedVersion,
                            fingerprint,
                            ConsentScopeEnforcementDecision.Outcome.GRANTED,
                            "CONSENT_SCOPE_GRANTED",
                            refreshed.status(),
                            refreshed.version(),
                            auditId,
                            entry.entryHash(),
                            List.of(),
                            0L,
                            now,
                            now.plus(idempotencyTtl),
                            null
                    );
                    idempotencyPort.commit(effectiveClientId, validatedKey, reserve.reservationToken(), record);
                    committed = true;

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
                    return new EnforcedScopeResult(decision, entry, refreshed.version(), false, validatedKey, auditId);
                } finally {
                    if (!committed) {
                        idempotencyPort.releaseReservation(effectiveClientId, validatedKey, reserve.reservationToken());
                    }
                }
            }

            Consent refreshed = validateLiveConsentForScope(
                    "ENFORCE_SCOPE", trimmedConsentId, trimmedScope, parsedRequested,
                    tokenContext, clientId, interactionId, expectedVersion,
                    normalizedTraceparent, startNanos, now);
            String grantedScope = refreshed.scope().asOAuthScope();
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
            String traceparent,
            String idempotencyKey
    ) {
        long startNanos = System.nanoTime();
        Instant now = clock.instant();
        String normalizedTraceparent = ConsentScopeTelemetryEvent.normalizeOrGenerateTraceparent(traceparent);
        String clientId = tokenContext == null ? null : tokenContext.clientId();
        String trimmedConsentId = trimOrNull(consentId);
        String trimmedAccountId = trimOrNull(accountId);

        if (idempotencyKey == null) {
            validateTokenPreconditions(
                    "ENFORCE_BALANCES", trimmedConsentId, clientId, interactionId, "balances",
                    tokenContext, normalizedTraceparent, startNanos, now);
            validateConsentIdOrDeny(
                    "ENFORCE_BALANCES", consentId, trimmedConsentId, clientId, interactionId, "balances",
                    true, normalizedTraceparent, startNanos, now);
            validateAccountIdOrDeny(
                    "ENFORCE_BALANCES", accountId, trimmedConsentId, clientId, interactionId, "balances",
                    normalizedTraceparent, startNanos, now);
            validateTokenConsentBinding(
                    "ENFORCE_BALANCES", trimmedConsentId, clientId, interactionId, "balances",
                    tokenContext, normalizedTraceparent, startNanos, now);
            validateHeadersAndVersionOrDeny(
                    "ENFORCE_BALANCES", trimmedConsentId, clientId, interactionId, "balances",
                    expectedVersion, traceparent, normalizedTraceparent, startNanos, now);

            EnforcedScopeResult enforced = enforceScope(
                    trimmedConsentId, "balances", tokenContext, interactionId, expectedVersion, traceparent, null);
            List<AispBalance> balances = aispDataPort.findBalances(trimmedAccountId, 50);
            if (balances.isEmpty()) {
                emitTelemetry(
                        "ENFORCE_BALANCES",
                        trimmedConsentId,
                        clientId,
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
            return new EnforcedBalanceResult(
                    enforced.decision(), balances, enforced.auditEntry(), enforced.consentVersion());
        }

        validateTokenPreconditions(
                "ENFORCE_BALANCES", trimmedConsentId, clientId, interactionId, "balances",
                tokenContext, normalizedTraceparent, startNanos, now);
        validateConsentIdOrDeny(
                "ENFORCE_BALANCES", consentId, trimmedConsentId, clientId, interactionId, "balances",
                true, normalizedTraceparent, startNanos, now);
        validateAccountIdOrDeny(
                "ENFORCE_BALANCES", accountId, trimmedConsentId, clientId, interactionId, "balances",
                normalizedTraceparent, startNanos, now);
        validateTokenConsentBinding(
                "ENFORCE_BALANCES", trimmedConsentId, clientId, interactionId, "balances",
                tokenContext, normalizedTraceparent, startNanos, now);
        validateHeadersAndVersionOrDeny(
                "ENFORCE_BALANCES", trimmedConsentId, clientId, interactionId, "balances",
                expectedVersion, traceparent, normalizedTraceparent, startNanos, now);
        String validatedKey = validateOptionalIdempotencyKey(
                "ENFORCE_BALANCES", trimmedConsentId, clientId, interactionId, "balances",
                idempotencyKey, normalizedTraceparent, startNanos, now);

        String effectiveClientId = resolveEffectiveClientId(clientId);
        ConsentScope balancesScope = ConsentScope.parseRequired("balances");
        String fingerprint = ConsentScopeIdempotencyRecord.computePayloadFingerprint(
                "ENFORCE_BALANCES", trimmedConsentId, "balances", trimmedAccountId, expectedVersion);

        ReentrantLock stripeLock = lockFor(trimmedConsentId);
        stripeLock.lock();
        try {
            ConsentScopeIdempotencyPort.ReserveResult reserve =
                    idempotencyPort.tryReserve(effectiveClientId, validatedKey, fingerprint, now);
            if (reserve.status() == ConsentScopeIdempotencyPort.ReserveStatus.PAYLOAD_CONFLICT) {
                throw denyIdempotencyConflict(
                        "ENFORCE_BALANCES", trimmedConsentId, clientId, interactionId, "balances",
                        reserve.existingRecord() == null ? null : reserve.existingRecord().grantedScope(),
                        "IDEMPOTENCY_PAYLOAD_CONFLICT",
                        "Idempotency-Key was already used with a different balance enforcement request",
                        validatedKey, reserve.existingFingerprint(), fingerprint,
                        normalizedTraceparent, startNanos, now);
            }
            if (reserve.status() == ConsentScopeIdempotencyPort.ReserveStatus.IN_PROGRESS_CONFLICT) {
                throw denyIdempotencyConflict(
                        "ENFORCE_BALANCES", trimmedConsentId, clientId, interactionId, "balances", null,
                        "IDEMPOTENCY_IN_PROGRESS",
                        "An identical idempotent balance enforcement request is currently in progress",
                        validatedKey, fingerprint, fingerprint,
                        normalizedTraceparent, startNanos, now);
            }
            if (reserve.status() == ConsentScopeIdempotencyPort.ReserveStatus.REPLAY_MATCH) {
                ConsentScopeIdempotencyRecord existing = reserve.existingRecord();
                // Fail-closed live consent check: never return cached balances after consent revocation or expiry.
                Consent refreshed = validateLiveConsentForScope(
                        "ENFORCE_BALANCES", trimmedConsentId, "balances", balancesScope,
                        tokenContext, clientId, interactionId, null,
                        normalizedTraceparent, startNanos, now);
                idempotencyPort.recordReplay(effectiveClientId, validatedKey, now);
                String replayAuditId = "aud-scope-" + UUID.randomUUID();
                ConsentScopeAuditEntry replayEntry = auditPort.append(
                        replayAuditId,
                        trimmedConsentId,
                        clientId,
                        interactionId,
                        ConsentScopeEnforcementDecision.Outcome.GRANTED,
                        "CONSENT_SCOPE_IDEMPOTENT_REPLAY",
                        "balances",
                        refreshed.scope().asOAuthScope(),
                        now
                );
                ConsentScopeEnforcementDecision decision = new ConsentScopeEnforcementDecision(
                        ConsentScopeEnforcementDecision.Outcome.GRANTED,
                        "CONSENT_SCOPE_IDEMPOTENT_REPLAY",
                        trimmedConsentId,
                        "balances",
                        existing.grantedScope(),
                        clientId,
                        interactionId,
                        existing.createdAt()
                );
                emitTelemetry(
                        "ENFORCE_BALANCES",
                        trimmedConsentId,
                        clientId,
                        interactionId,
                        normalizedTraceparent,
                        ConsentScopeEnforcementDecision.Outcome.GRANTED,
                        "CONSENT_SCOPE_IDEMPOTENT_REPLAY",
                        elapsedMicros(startNanos),
                        replayAuditId,
                        replayEntry.entryHash(),
                        now
                );
                return new EnforcedBalanceResult(
                        decision,
                        existing.cachedBalances(),
                        replayEntry,
                        existing.consentVersion(),
                        true,
                        validatedKey,
                        existing.originalAuditId()
                );
            }

            boolean committed = false;
            try {
                Consent refreshed = validateLiveConsentForScope(
                        "ENFORCE_BALANCES", trimmedConsentId, "balances", balancesScope,
                        tokenContext, clientId, interactionId, expectedVersion,
                        normalizedTraceparent, startNanos, now);
                List<AispBalance> balances = aispDataPort.findBalances(trimmedAccountId, 50);
                if (balances.isEmpty()) {
                    emitTelemetry(
                            "ENFORCE_BALANCES",
                            trimmedConsentId,
                            clientId,
                            interactionId,
                            normalizedTraceparent,
                            ConsentScopeEnforcementDecision.Outcome.DENIED,
                            "ACCOUNT_NOT_FOUND",
                            elapsedMicros(startNanos),
                            "",
                            "",
                            now
                    );
                    throw new AispAccountNotFoundException("Account balances not found for account: " + accountId);
                }

                String grantedScope = refreshed.scope().asOAuthScope();
                String auditId = "aud-scope-" + UUID.randomUUID();
                ConsentScopeAuditEntry entry = auditPort.append(
                        auditId,
                        trimmedConsentId,
                        clientId,
                        interactionId,
                        ConsentScopeEnforcementDecision.Outcome.GRANTED,
                        "CONSENT_SCOPE_GRANTED",
                        "balances",
                        grantedScope,
                        now
                );
                ConsentScopeIdempotencyRecord record = new ConsentScopeIdempotencyRecord(
                        effectiveClientId,
                        validatedKey,
                        "ENFORCE_BALANCES",
                        trimmedConsentId,
                        "balances",
                        grantedScope,
                        trimmedAccountId,
                        expectedVersion,
                        fingerprint,
                        ConsentScopeEnforcementDecision.Outcome.GRANTED,
                        "CONSENT_SCOPE_GRANTED",
                        refreshed.status(),
                        refreshed.version(),
                        auditId,
                        entry.entryHash(),
                        balances,
                        0L,
                        now,
                        now.plus(idempotencyTtl),
                        null
                );
                idempotencyPort.commit(effectiveClientId, validatedKey, reserve.reservationToken(), record);
                committed = true;

                ConsentScopeEnforcementDecision decision = new ConsentScopeEnforcementDecision(
                        ConsentScopeEnforcementDecision.Outcome.GRANTED,
                        "CONSENT_SCOPE_GRANTED",
                        trimmedConsentId,
                        "balances",
                        grantedScope,
                        clientId,
                        interactionId,
                        now
                );
                emitTelemetry(
                        "ENFORCE_BALANCES",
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
                return new EnforcedBalanceResult(
                        decision, balances, entry, refreshed.version(), false, validatedKey, auditId);
            } finally {
                if (!committed) {
                    idempotencyPort.releaseReservation(effectiveClientId, validatedKey, reserve.reservationToken());
                }
            }
        } finally {
            stripeLock.unlock();
        }
    }

    @Override
    public RevocationResult revokeConsent(
            String consentId,
            Long expectedVersion,
            ConsentTokenContext tokenContext,
            String interactionId,
            String traceparent,
            String idempotencyKey
    ) {
        long startNanos = System.nanoTime();
        Instant now = clock.instant();
        String normalizedTraceparent = ConsentScopeTelemetryEvent.normalizeOrGenerateTraceparent(traceparent);
        String clientId = tokenContext == null ? null : tokenContext.clientId();
        String trimmedConsentId = trimOrNull(consentId);

        validateTokenPreconditions(
                "REVOKE_CONSENT", trimmedConsentId, clientId, interactionId, "revoke",
                tokenContext, normalizedTraceparent, startNanos, now);
        validateConsentIdOrDeny(
                "REVOKE_CONSENT", consentId, trimmedConsentId, clientId, interactionId, "revoke",
                true, normalizedTraceparent, startNanos, now);
        validateTokenConsentBinding(
                "REVOKE_CONSENT", trimmedConsentId, clientId, interactionId, "revoke",
                tokenContext, normalizedTraceparent, startNanos, now);
        validateHeadersAndVersionOrDeny(
                "REVOKE_CONSENT", trimmedConsentId, clientId, interactionId, "revoke",
                expectedVersion, traceparent, normalizedTraceparent, startNanos, now);

        if (idempotencyKey == null && requireIdempotencyKeyForRevocation) {
            if (!idempotencyEnabled) {
                throw new ConsentIdempotencyDisabledException("Consent scope idempotency is disabled");
            }
            throw deny("REVOKE_CONSENT", trimmedConsentId, clientId, interactionId, "revoke", null,
                    "IDEMPOTENCY_KEY_REQUIRED", "Idempotency-Key header is required for atomic consent revocation",
                    normalizedTraceparent, startNanos, now);
        }
        String validatedKey = validateOptionalIdempotencyKey(
                "REVOKE_CONSENT", trimmedConsentId, clientId, interactionId, "revoke",
                idempotencyKey, normalizedTraceparent, startNanos, now);
        String effectiveClientId = resolveEffectiveClientId(clientId);

        ReentrantLock stripeLock = lockFor(trimmedConsentId);
        stripeLock.lock();
        try {
            if (validatedKey != null) {
                String fingerprint = ConsentScopeIdempotencyRecord.computePayloadFingerprint(
                        "REVOKE_CONSENT", trimmedConsentId, "revoke", null, expectedVersion);
                ConsentScopeIdempotencyPort.ReserveResult reserve =
                        idempotencyPort.tryReserve(effectiveClientId, validatedKey, fingerprint, now);
                if (reserve.status() == ConsentScopeIdempotencyPort.ReserveStatus.PAYLOAD_CONFLICT) {
                    throw denyIdempotencyConflict(
                            "REVOKE_CONSENT", trimmedConsentId, clientId, interactionId, "revoke",
                            reserve.existingRecord() == null ? null : reserve.existingRecord().grantedScope(),
                            "IDEMPOTENCY_PAYLOAD_CONFLICT",
                            "Idempotency-Key was already used with a different consent operation",
                            validatedKey, reserve.existingFingerprint(), fingerprint,
                            normalizedTraceparent, startNanos, now);
                }
                if (reserve.status() == ConsentScopeIdempotencyPort.ReserveStatus.IN_PROGRESS_CONFLICT) {
                    throw denyIdempotencyConflict(
                            "REVOKE_CONSENT", trimmedConsentId, clientId, interactionId, "revoke", null,
                            "IDEMPOTENCY_IN_PROGRESS",
                            "An identical idempotent revocation request is currently in progress",
                            validatedKey, fingerprint, fingerprint,
                            normalizedTraceparent, startNanos, now);
                }
                if (reserve.status() == ConsentScopeIdempotencyPort.ReserveStatus.REPLAY_MATCH) {
                    ConsentScopeIdempotencyRecord existing = reserve.existingRecord();
                    idempotencyPort.recordReplay(effectiveClientId, validatedKey, now);
                    String replayAuditId = "aud-scope-" + UUID.randomUUID();
                    ConsentScopeAuditEntry replayEntry = auditPort.append(
                            replayAuditId,
                            trimmedConsentId,
                            clientId,
                            interactionId,
                            ConsentScopeEnforcementDecision.Outcome.GRANTED,
                            "CONSENT_REVOCATION_IDEMPOTENT_REPLAY",
                            "revoke",
                            existing.grantedScope(),
                            now
                    );
                    emitTelemetry(
                            "REVOKE_CONSENT",
                            trimmedConsentId,
                            clientId,
                            interactionId,
                            normalizedTraceparent,
                            ConsentScopeEnforcementDecision.Outcome.GRANTED,
                            "CONSENT_REVOCATION_IDEMPOTENT_REPLAY",
                            elapsedMicros(startNanos),
                            replayAuditId,
                            replayEntry.entryHash(),
                            now
                    );
                    return new RevocationResult(
                            trimmedConsentId,
                            ConsentStatus.REVOKED,
                            existing.consentVersion(),
                            replayEntry,
                            true,
                            validatedKey,
                            existing.originalAuditId()
                    );
                }

                boolean committed = false;
                try {
                    RevocationResult executed = executeAtomicRevocation(
                            trimmedConsentId, expectedVersion, clientId, interactionId,
                            normalizedTraceparent, startNanos, now, validatedKey);
                    ConsentScopeIdempotencyRecord record = new ConsentScopeIdempotencyRecord(
                            effectiveClientId,
                            validatedKey,
                            "REVOKE_CONSENT",
                            trimmedConsentId,
                            "revoke",
                            executed.auditEntry().grantedScope(),
                            null,
                            expectedVersion,
                            fingerprint,
                            ConsentScopeEnforcementDecision.Outcome.GRANTED,
                            "CONSENT_REVOKED_ATOMIC",
                            executed.status(),
                            executed.consentVersion(),
                            executed.auditEntry().auditId(),
                            executed.auditEntry().entryHash(),
                            List.of(),
                            0L,
                            now,
                            now.plus(idempotencyTtl),
                            null
                    );
                    idempotencyPort.commit(effectiveClientId, validatedKey, reserve.reservationToken(), record);
                    committed = true;
                    return executed;
                } finally {
                    if (!committed) {
                        idempotencyPort.releaseReservation(effectiveClientId, validatedKey, reserve.reservationToken());
                    }
                }
            }

            return executeAtomicRevocation(
                    trimmedConsentId, expectedVersion, clientId, interactionId,
                    normalizedTraceparent, startNanos, now, null);
        } finally {
            stripeLock.unlock();
        }
    }

    @Override
    public Optional<ConsentScopeIdempotencyRecord> getIdempotencyRecord(
            String consentId,
            String idempotencyKey,
            ConsentTokenContext tokenContext
    ) {
        if (!idempotencyEnabled) {
            throw new ConsentIdempotencyDisabledException("Consent scope idempotency is disabled");
        }
        long startNanos = System.nanoTime();
        Instant now = clock.instant();
        String normalizedTraceparent = ConsentScopeTelemetryEvent.normalizeOrGenerateTraceparent(null);
        String clientId = tokenContext == null ? null : tokenContext.clientId();
        String trimmedConsentId = trimOrNull(consentId);

        validateTokenPreconditions(
                "LOOKUP_IDEMPOTENCY", trimmedConsentId, clientId, null, "idempotency",
                tokenContext, normalizedTraceparent, startNanos, now);
        validateConsentIdOrDeny(
                "LOOKUP_IDEMPOTENCY", consentId, trimmedConsentId, clientId, null, "idempotency",
                false, normalizedTraceparent, startNanos, now);
        validateTokenConsentBinding(
                "LOOKUP_IDEMPOTENCY", trimmedConsentId, clientId, null, "idempotency",
                tokenContext, normalizedTraceparent, startNanos, now);
        if (inputValidationPolicy.enabled()) {
            ConsentInputViolation keyViolation = inputValidator.validateIdempotencyKey(idempotencyKey).orElse(null);
            if (idempotencyKey == null || keyViolation != null) {
                throw deny("LOOKUP_IDEMPOTENCY", trimmedConsentId, clientId, null, "idempotency", null,
                        "INVALID_IDEMPOTENCY_KEY",
                        keyViolation == null ? "Valid Idempotency-Key is required" : keyViolation.message(),
                        normalizedTraceparent, startNanos, now);
            }
        } else if (!ConsentScopeIdempotencyRecord.isValidKey(idempotencyKey)) {
            throw deny("LOOKUP_IDEMPOTENCY", trimmedConsentId, clientId, null, "idempotency", null,
                    "INVALID_IDEMPOTENCY_KEY", "Consent ID and valid Idempotency-Key are required",
                    normalizedTraceparent, startNanos, now);
        }
        String effectiveClientId = resolveEffectiveClientId(clientId);
        return idempotencyPort.find(effectiveClientId, idempotencyKey, now)
                .filter(rec -> trimmedConsentId.equals(rec.consentId()));
    }

    @Override
    public List<ConsentScopeAuditEntry> getAuditTrail(String consentId) {
        if (inputValidationPolicy.enabled()) {
            ConsentInputViolation violation = inputValidator.validateConsentId(consentId, false).orElse(null);
            if (violation != null) {
                throw new IllegalArgumentException(violation.message());
            }
        }
        return auditPort.findByConsentId(trimOrNull(consentId));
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
        if (inputValidationPolicy.enabled()) {
            ConsentInputViolation violation = inputValidator.validateConsentId(consentId, false).orElse(null);
            if (violation != null) {
                throw new IllegalArgumentException(violation.message());
            }
        } else if (trimmedConsentId == null) {
            throw new IllegalArgumentException("consentId is required");
        }
        if (maxItems < 1 || maxItems > maxRecentFailures) {
            throw new IllegalArgumentException("limit must be between 1 and " + maxRecentFailures);
        }
        return observabilityPort.recentFailuresForConsent(trimmedConsentId, maxItems);
    }

    @Override
    public ConsentInputValidationReport validateEnforcementInput(
            String operation,
            String consentId,
            String requestedScope,
            String accountId,
            Long expectedVersion,
            ConsentTokenContext tokenContext,
            String interactionId,
            String traceparent,
            String idempotencyKey
    ) {
        if (!inputValidationPolicy.enabled()) {
            throw new ConsentInputValidationDisabledException(
                    "Consent scope input validation preflight is disabled");
        }
        long startNanos = System.nanoTime();
        Instant now = clock.instant();
        String normalizedTraceparent = ConsentScopeTelemetryEvent.normalizeOrGenerateTraceparent(traceparent);
        String clientId = tokenContext == null ? null : tokenContext.clientId();
        String trimmedConsentId = trimOrNull(consentId);
        String normalizedOp = inputValidator.normalizeOperation(operation);

        validateTokenPreconditions(
                "VALIDATE_INPUT", trimmedConsentId, clientId, interactionId, requestedScope,
                tokenContext, normalizedTraceparent, startNanos, now);

        List<ConsentInputViolation> violations = inputValidator.validatePreflight(
                operation, consentId, requestedScope, accountId, expectedVersion,
                interactionId, traceparent, idempotencyKey);
        boolean consentIdValid = violations.stream().noneMatch(v -> "consentId".equals(v.field()));
        if (consentIdValid) {
            validateTokenConsentBinding(
                    "VALIDATE_INPUT", trimmedConsentId, clientId, interactionId, requestedScope,
                    tokenContext, normalizedTraceparent, startNanos, now);
        }

        if (!violations.isEmpty()) {
            String primaryCode = violations.get(0).code();
            String auditId = "aud-scope-" + UUID.randomUUID();
            ConsentScopeAuditEntry entry = auditPort.append(
                    auditId,
                    ConsentInputValidator.sanitizeForAudit(trimmedConsentId),
                    clientId,
                    ConsentInputValidator.sanitizeForAudit(interactionId),
                    ConsentScopeEnforcementDecision.Outcome.DENIED,
                    primaryCode,
                    ConsentInputValidator.sanitizeForAudit(requestedScope),
                    null,
                    now
            );
            emitTelemetry(
                    "VALIDATE_INPUT",
                    ConsentInputValidator.sanitizeForAudit(trimmedConsentId),
                    clientId,
                    ConsentInputValidator.sanitizeForAudit(interactionId),
                    normalizedTraceparent,
                    ConsentScopeEnforcementDecision.Outcome.DENIED,
                    primaryCode,
                    elapsedMicros(startNanos),
                    auditId,
                    entry.entryHash(),
                    now
            );
            return ConsentInputValidationReport.invalid(
                    normalizedOp,
                    trimmedConsentId,
                    violations,
                    auditId,
                    entry.entryHash(),
                    normalizedTraceparent,
                    now
            );
        }

        String normalizedScope = switch (normalizedOp) {
            case "ENFORCE_SCOPE" -> inputValidator.validateRequestedScope(requestedScope).parsedScope().asOAuthScope();
            case "ENFORCE_BALANCES" -> "balances";
            case "REVOKE_CONSENT" -> "revoke";
            default -> "";
        };
        String auditId = "aud-scope-" + UUID.randomUUID();
        ConsentScopeAuditEntry entry = auditPort.append(
                auditId,
                trimmedConsentId,
                clientId,
                ConsentInputValidator.sanitizeForAudit(interactionId),
                ConsentScopeEnforcementDecision.Outcome.GRANTED,
                "INPUT_VALID",
                normalizedScope,
                null,
                now
        );
        emitTelemetry(
                "VALIDATE_INPUT",
                trimmedConsentId,
                clientId,
                ConsentInputValidator.sanitizeForAudit(interactionId),
                normalizedTraceparent,
                ConsentScopeEnforcementDecision.Outcome.GRANTED,
                "INPUT_VALID",
                elapsedMicros(startNanos),
                auditId,
                entry.entryHash(),
                now
        );
        return ConsentInputValidationReport.valid(
                normalizedOp,
                trimmedConsentId,
                normalizedScope,
                auditId,
                entry.entryHash(),
                normalizedTraceparent,
                now
        );
    }

    private Consent validateLiveConsentForScope(
            String operation,
            String trimmedConsentId,
            String trimmedScope,
            ConsentScope parsedRequested,
            ConsentTokenContext tokenContext,
            String clientId,
            String interactionId,
            Long expectedVersion,
            String normalizedTraceparent,
            long startNanos,
            Instant now
    ) {
        Consent consent = consentRepository.findById(trimmedConsentId).orElse(null);
        if (consent == null) {
            throw deny(operation, trimmedConsentId, clientId, interactionId, trimmedScope, null,
                    "CONSENT_NOT_FOUND", "Consent not found: " + trimmedConsentId,
                    normalizedTraceparent, startNanos, now);
        }

        Consent refreshed = consent.expireIfNeeded(now);
        if (!refreshed.equals(consent) && !consentRepository.compareAndSet(refreshed, consent.version())) {
            long actualVersion = consentRepository.findById(trimmedConsentId)
                    .map(Consent::version)
                    .orElse(consent.version());
            throw denyConflict(operation, trimmedConsentId, clientId, interactionId, trimmedScope,
                    consent.scope().asOAuthScope(), "CONSENT_CONCURRENCY_CONFLICT",
                    "Concurrent consent state modification detected during expiry evaluation",
                    consent.version(), actualVersion, normalizedTraceparent, startNanos, now);
        }

        String grantedScope = refreshed.scope().asOAuthScope();
        if (expectedVersion != null && refreshed.version() != expectedVersion) {
            throw denyConflict(operation, trimmedConsentId, clientId, interactionId, trimmedScope,
                    grantedScope, "CONSENT_VERSION_CONFLICT",
                    "Stale consent version: expected " + expectedVersion + " but current is " + refreshed.version(),
                    expectedVersion, refreshed.version(), normalizedTraceparent, startNanos, now);
        }

        if (refreshed.status() == ConsentStatus.EXPIRED) {
            throw deny(operation, trimmedConsentId, clientId, interactionId, trimmedScope, grantedScope,
                    "CONSENT_EXPIRED", "Consent has expired; re-authentication is required",
                    normalizedTraceparent, startNanos, now);
        }
        if (refreshed.status() == ConsentStatus.REVOKED) {
            throw deny(operation, trimmedConsentId, clientId, interactionId, trimmedScope, grantedScope,
                    "CONSENT_REVOKED", "Consent has been revoked",
                    normalizedTraceparent, startNanos, now);
        }
        if (refreshed.status() != ConsentStatus.AUTHORISED) {
            throw deny(operation, trimmedConsentId, clientId, interactionId, trimmedScope, grantedScope,
                    "CONSENT_NOT_AUTHORISED", "Consent is not authorised",
                    normalizedTraceparent, startNanos, now);
        }
        if (!refreshed.scope().includes(parsedRequested)) {
            throw deny(operation, trimmedConsentId, clientId, interactionId, trimmedScope, grantedScope,
                    "CONSENT_SCOPE_INSUFFICIENT", "Requested scope exceeds authorised consent scope",
                    normalizedTraceparent, startNanos, now);
        }
        if (!tokenContext.hasScope(parsedRequested.asOAuthScope())) {
            throw deny(operation, trimmedConsentId, clientId, interactionId, trimmedScope, grantedScope,
                    "TOKEN_SCOPE_INSUFFICIENT", "Access token does not include requested scope",
                    normalizedTraceparent, startNanos, now);
        }
        return refreshed;
    }

    private RevocationResult executeAtomicRevocation(
            String trimmedConsentId,
            Long expectedVersion,
            String clientId,
            String interactionId,
            String normalizedTraceparent,
            long startNanos,
            Instant now,
            String validatedKey
    ) {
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
        return new RevocationResult(
                trimmedConsentId, revoked.status(), revoked.version(), entry, false, validatedKey, auditId);
    }

    private String validateOptionalIdempotencyKey(
            String operation,
            String trimmedConsentId,
            String clientId,
            String interactionId,
            String requestedScope,
            String idempotencyKey,
            String traceparent,
            long startNanos,
            Instant now
    ) {
        if (idempotencyKey == null) {
            return null;
        }
        if (!idempotencyEnabled) {
            throw new ConsentIdempotencyDisabledException("Consent scope idempotency is disabled");
        }
        if (inputValidationPolicy.enabled()) {
            ConsentInputViolation violation = inputValidator.validateIdempotencyKey(idempotencyKey).orElse(null);
            if (violation != null) {
                throw deny(operation, trimmedConsentId, clientId, interactionId, requestedScope, null,
                        violation.code(), violation.message(), traceparent, startNanos, now);
            }
            return idempotencyKey;
        }
        if (!ConsentScopeIdempotencyRecord.isValidKey(idempotencyKey)) {
            throw deny(operation, trimmedConsentId, clientId, interactionId, requestedScope, null,
                    "INVALID_IDEMPOTENCY_KEY",
                    "Idempotency-Key must be 1..128 safe ASCII characters [A-Za-z0-9._:-]",
                    traceparent, startNanos, now);
        }
        return idempotencyKey;
    }

    private void validateConsentIdOrDeny(
            String operation,
            String rawConsentId,
            String trimmedConsentId,
            String clientId,
            String interactionId,
            String requestedScope,
            boolean blankAsInvalidScope,
            String normalizedTraceparent,
            long startNanos,
            Instant now
    ) {
        if (inputValidationPolicy.enabled()) {
            ConsentInputViolation violation = inputValidator.validateConsentId(rawConsentId, blankAsInvalidScope).orElse(null);
            if (violation != null) {
                throw deny(operation, trimmedConsentId, clientId, interactionId, requestedScope, null,
                        violation.code(), violation.message(), normalizedTraceparent, startNanos, now);
            }
        } else if (trimmedConsentId == null) {
            throw deny(operation, null, clientId, interactionId, requestedScope, null,
                    blankAsInvalidScope ? "INVALID_SCOPE_REQUEST" : "INVALID_CONSENT_ID",
                    "Consent ID is required", normalizedTraceparent, startNanos, now);
        }
    }

    private void validateAccountIdOrDeny(
            String operation,
            String rawAccountId,
            String trimmedConsentId,
            String clientId,
            String interactionId,
            String requestedScope,
            String normalizedTraceparent,
            long startNanos,
            Instant now
    ) {
        if (inputValidationPolicy.enabled()) {
            ConsentInputViolation violation = inputValidator.validateAccountId(rawAccountId, true).orElse(null);
            if (violation != null) {
                throw deny(operation, trimmedConsentId, clientId, interactionId, requestedScope, null,
                        violation.code(), violation.message(), normalizedTraceparent, startNanos, now);
            }
        } else if (trimOrNull(rawAccountId) == null) {
            throw deny(operation, trimmedConsentId, clientId, interactionId, requestedScope, null,
                    "INVALID_SCOPE_REQUEST", "Consent ID and account ID are required",
                    normalizedTraceparent, startNanos, now);
        }
    }

    private void validateHeadersAndVersionOrDeny(
            String operation,
            String trimmedConsentId,
            String clientId,
            String interactionId,
            String requestedScope,
            Long expectedVersion,
            String rawTraceparent,
            String normalizedTraceparent,
            long startNanos,
            Instant now
    ) {
        if (!inputValidationPolicy.enabled()) {
            return;
        }
        ConsentInputViolation interactionViolation = inputValidator.validateInteractionId(interactionId).orElse(null);
        if (interactionViolation != null) {
            throw deny(operation, trimmedConsentId, clientId, interactionId, requestedScope, null,
                    interactionViolation.code(), interactionViolation.message(), normalizedTraceparent, startNanos, now);
        }
        ConsentInputViolation traceViolation = inputValidator.validateTraceparent(rawTraceparent).orElse(null);
        if (traceViolation != null) {
            throw deny(operation, trimmedConsentId, clientId, interactionId, requestedScope, null,
                    traceViolation.code(), traceViolation.message(), normalizedTraceparent, startNanos, now);
        }
        ConsentInputViolation versionViolation = inputValidator.validateExpectedVersion(expectedVersion).orElse(null);
        if (versionViolation != null) {
            throw deny(operation, trimmedConsentId, clientId, interactionId, requestedScope, null,
                    versionViolation.code(), versionViolation.message(), normalizedTraceparent, startNanos, now);
        }
    }

    private ConsentScope parseAndValidateRequestedScope(
            String operation,
            String trimmedConsentId,
            String clientId,
            String interactionId,
            String rawScope,
            String trimmedScope,
            String normalizedTraceparent,
            long startNanos,
            Instant now
    ) {
        if (inputValidationPolicy.enabled()) {
            ConsentInputValidator.ScopeValidationResult scopeResult = inputValidator.validateRequestedScope(rawScope);
            if (!scopeResult.isValid()) {
                ConsentInputViolation v = scopeResult.violation();
                throw deny(operation, trimmedConsentId, clientId, interactionId, trimmedScope, null,
                        v.code(), v.message(), normalizedTraceparent, startNanos, now);
            }
            return scopeResult.parsedScope();
        }
        try {
            return ConsentScope.parseRequired(trimmedScope);
        } catch (InvalidConsentScopeException ex) {
            throw deny(operation, trimmedConsentId, clientId, interactionId, trimmedScope, null,
                    "INVALID_SCOPE_REQUEST", ex.getMessage(), normalizedTraceparent, startNanos, now);
        }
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
        String safeConsentId = ConsentInputValidator.sanitizeForAudit(consentId);
        String safeInteractionId = ConsentInputValidator.sanitizeForAudit(interactionId);
        String safeRequestedScope = ConsentInputValidator.sanitizeForAudit(requestedScope);
        String auditId = "aud-scope-" + UUID.randomUUID();
        ConsentScopeAuditEntry entry = auditPort.append(
                auditId,
                safeConsentId,
                clientId,
                safeInteractionId,
                ConsentScopeEnforcementDecision.Outcome.DENIED,
                reasonCode,
                safeRequestedScope,
                grantedScope,
                now
        );
        emitTelemetry(
                operation,
                safeConsentId,
                clientId,
                safeInteractionId,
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

    private ConsentScopeIdempotencyConflictException denyIdempotencyConflict(
            String operation,
            String consentId,
            String clientId,
            String interactionId,
            String requestedScope,
            String grantedScope,
            String reasonCode,
            String message,
            String idempotencyKey,
            String expectedFingerprint,
            String actualFingerprint,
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
        return new ConsentScopeIdempotencyConflictException(
                reasonCode,
                message,
                auditId,
                entry.entryHash(),
                idempotencyKey,
                expectedFingerprint,
                actualFingerprint,
                traceparent
        );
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

    private static String resolveEffectiveClientId(String clientId) {
        return clientId == null || clientId.isBlank() ? ANONYMOUS_CLIENT : clientId.trim();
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
