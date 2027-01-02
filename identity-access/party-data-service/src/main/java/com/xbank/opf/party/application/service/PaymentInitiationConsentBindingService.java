package com.xbank.opf.party.application.service;

import com.xbank.opf.party.application.port.in.BindPaymentInitiationConsentUseCase;
import com.xbank.opf.party.domain.model.Consent;
import com.xbank.opf.party.domain.model.ConsentScope;
import com.xbank.opf.party.domain.model.ConsentStatus;
import com.xbank.opf.party.domain.model.PaymentBindingFailureCategory;
import com.xbank.opf.party.domain.model.PaymentBindingObservabilityDisabledException;
import com.xbank.opf.party.domain.model.PaymentBindingObservabilitySnapshot;
import com.xbank.opf.party.domain.model.PaymentBindingTelemetryEvent;
import com.xbank.opf.party.domain.model.PaymentConsentBindingAuditRecord;
import com.xbank.opf.party.domain.model.PaymentConsentBindingException;
import com.xbank.opf.party.domain.model.PaymentIdempotencyDisabledException;
import com.xbank.opf.party.domain.model.PaymentIdempotencyRecord;
import com.xbank.opf.party.domain.model.PaymentInitiationBindingRequest;
import com.xbank.opf.party.domain.model.PaymentInitiationReceipt;
import com.xbank.opf.party.domain.port.out.ConsentRepositoryPort;
import com.xbank.opf.party.domain.port.out.PaymentBindingObservabilityPort;
import com.xbank.opf.party.domain.port.out.PaymentConsentBindingAuditPort;
import com.xbank.opf.party.domain.port.out.PaymentIdempotencyPort;
import com.xbank.opf.party.domain.port.out.PaymentInitiationBindingPort;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Single-domain hexagonal application service enforcing Open Finance single-use payment consent binding,
 * client-scoped idempotency replay/conflict detection, tamper-evident SHA-256 hash-chained
 * state-transition compliance auditing, and bounded operational observability telemetry with fail-safe
 * sink isolation (OPF-131 / OPF-136 / OPF-148).
 */
public class PaymentInitiationConsentBindingService implements BindPaymentInitiationConsentUseCase {

    private static final ConsentScope PAYMENTS_SCOPE = ConsentScope.parseRequired("payments");
    private static final String STATE_UNKNOWN = "UNKNOWN";
    private static final String STATE_AUTHORISED = ConsentStatus.AUTHORISED.name();
    private static final String STATE_CONSUMED = "CONSUMED";
    private static final String OPERATION_INITIATE_PAYMENT = "INITIATE_PAYMENT";
    private static final int LOCK_STRIPES = 64;
    private static final int DEFAULT_MAX_RECENT_FAILURES = 50;
    private static final int HARD_MAX_RECENT_FAILURES = 500;
    private static final double DEFAULT_ALERT_DENIAL_RATE = 0.25d;
    private static final int DEFAULT_MIN_ALERT_SAMPLES = 4;
    private static final Duration DEFAULT_IDEMPOTENCY_TTL = Duration.ofHours(24);

    private final ConsentRepositoryPort consentRepository;
    private final PaymentInitiationBindingPort bindingPort;
    private final PaymentConsentBindingAuditPort auditPort;
    private final PaymentBindingObservabilityPort observabilityPort;
    private final PaymentIdempotencyPort idempotencyPort;
    private final Clock clock;
    private final boolean observabilityEnabled;
    private final int maxRecentFailures;
    private final double alertDenialRateThreshold;
    private final int minAlertSamples;
    private final boolean idempotencyEnabled;
    private final Duration idempotencyTtl;
    private final ReentrantLock[] consentLocks;
    private final AtomicLong sinkFailureCount = new AtomicLong();

    public PaymentInitiationConsentBindingService(
            ConsentRepositoryPort consentRepository,
            PaymentInitiationBindingPort bindingPort,
            PaymentConsentBindingAuditPort auditPort,
            Clock clock
    ) {
        this(
                consentRepository,
                bindingPort,
                auditPort,
                PaymentBindingObservabilityPort.noop(),
                PaymentIdempotencyPort.noop(),
                clock,
                true,
                DEFAULT_MAX_RECENT_FAILURES,
                DEFAULT_ALERT_DENIAL_RATE,
                DEFAULT_MIN_ALERT_SAMPLES,
                true,
                DEFAULT_IDEMPOTENCY_TTL
        );
    }

    public PaymentInitiationConsentBindingService(
            ConsentRepositoryPort consentRepository,
            PaymentInitiationBindingPort bindingPort,
            PaymentConsentBindingAuditPort auditPort,
            PaymentBindingObservabilityPort observabilityPort,
            Clock clock
    ) {
        this(
                consentRepository,
                bindingPort,
                auditPort,
                observabilityPort,
                PaymentIdempotencyPort.noop(),
                clock,
                true,
                DEFAULT_MAX_RECENT_FAILURES,
                DEFAULT_ALERT_DENIAL_RATE,
                DEFAULT_MIN_ALERT_SAMPLES,
                true,
                DEFAULT_IDEMPOTENCY_TTL
        );
    }

    public PaymentInitiationConsentBindingService(
            ConsentRepositoryPort consentRepository,
            PaymentInitiationBindingPort bindingPort,
            PaymentConsentBindingAuditPort auditPort,
            PaymentBindingObservabilityPort observabilityPort,
            Clock clock,
            boolean observabilityEnabled,
            int maxRecentFailures,
            double alertDenialRateThreshold,
            int minAlertSamples
    ) {
        this(
                consentRepository,
                bindingPort,
                auditPort,
                observabilityPort,
                PaymentIdempotencyPort.noop(),
                clock,
                observabilityEnabled,
                maxRecentFailures,
                alertDenialRateThreshold,
                minAlertSamples,
                true,
                DEFAULT_IDEMPOTENCY_TTL
        );
    }

    public PaymentInitiationConsentBindingService(
            ConsentRepositoryPort consentRepository,
            PaymentInitiationBindingPort bindingPort,
            PaymentConsentBindingAuditPort auditPort,
            PaymentBindingObservabilityPort observabilityPort,
            PaymentIdempotencyPort idempotencyPort,
            Clock clock,
            boolean observabilityEnabled,
            int maxRecentFailures,
            double alertDenialRateThreshold,
            int minAlertSamples,
            boolean idempotencyEnabled,
            Duration idempotencyTtl
    ) {
        this.consentRepository = Objects.requireNonNull(consentRepository, "consentRepository is required");
        this.bindingPort = Objects.requireNonNull(bindingPort, "bindingPort is required");
        this.auditPort = Objects.requireNonNull(auditPort, "auditPort is required");
        this.observabilityPort = Objects.requireNonNull(observabilityPort, "observabilityPort is required");
        this.idempotencyPort = Objects.requireNonNull(idempotencyPort, "idempotencyPort is required");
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
        if (idempotencyTtl == null || idempotencyTtl.isZero() || idempotencyTtl.isNegative()) {
            throw new IllegalArgumentException("idempotencyTtl must be strictly positive");
        }
        this.observabilityEnabled = observabilityEnabled;
        this.maxRecentFailures = maxRecentFailures;
        this.alertDenialRateThreshold = alertDenialRateThreshold;
        this.minAlertSamples = minAlertSamples;
        this.idempotencyEnabled = idempotencyEnabled;
        this.idempotencyTtl = idempotencyTtl;
        this.consentLocks = new ReentrantLock[LOCK_STRIPES];
        for (int i = 0; i < LOCK_STRIPES; i++) {
            this.consentLocks[i] = new ReentrantLock();
        }
    }

    @Override
    public PaymentInitiationReceipt initiatePayment(PaymentInitiationBindingRequest request) {
        long startNanos = System.nanoTime();
        Instant now = clock.instant();
        String normalizedTraceparent = PaymentBindingTelemetryEvent.normalizeOrGenerateTraceparent(
                request == null ? null : request.traceparent());
        if (request == null) {
            throw deny(null, null, null, null, "", STATE_UNKNOWN,
                    "INVALID_PAYMENT_REQUEST", "Payment binding request is required",
                    false, normalizedTraceparent, startNanos, now);
        }

        String consentId = trimOrNull(request.consentId());
        String idempotencyKey = trimOrNull(request.idempotencyKey());
        String creditorAccount = trimOrNull(request.creditorAccount());
        String currency = trimOrNull(request.currency());
        String clientId = trimOrNull(request.clientId());
        String boundConsentId = trimOrNull(request.tokenBoundConsentId());
        String interactionId = trimOrNull(request.interactionId());
        String fingerprint = request.payloadFingerprint();

        if (!idempotencyEnabled) {
            throw new PaymentIdempotencyDisabledException(
                    "Payment initiation idempotency is disabled", normalizedTraceparent);
        }
        if (idempotencyKey == null) {
            throw deny(consentId, null, clientId, interactionId, fingerprint, STATE_UNKNOWN,
                    "IDEMPOTENCY_KEY_REQUIRED", "Idempotency-Key header is required for payment initiation",
                    false, normalizedTraceparent, startNanos, now);
        }
        if (!PaymentIdempotencyRecord.isValidKey(idempotencyKey)) {
            throw deny(consentId, idempotencyKey, clientId, interactionId, fingerprint, STATE_UNKNOWN,
                    "INVALID_IDEMPOTENCY_KEY",
                    "Idempotency-Key must be 1..128 safe ASCII characters [A-Za-z0-9._:-]",
                    false, normalizedTraceparent, startNanos, now);
        }
        if (consentId == null
                || creditorAccount == null
                || clientId == null
                || request.amount() == null
                || request.amount().compareTo(BigDecimal.ZERO) <= 0
                || currency == null
                || currency.length() != 3) {
            throw deny(consentId, idempotencyKey, clientId, interactionId, fingerprint, STATE_UNKNOWN,
                    "INVALID_PAYMENT_REQUEST", "Payment initiation request is missing required fields or has invalid amount/currency",
                    false, normalizedTraceparent, startNanos, now);
        }
        if (boundConsentId == null || !consentId.equals(boundConsentId)) {
            throw deny(consentId, idempotencyKey, clientId, interactionId, fingerprint, STATE_UNKNOWN,
                    "CONSENT_TOKEN_MISMATCH", "Access token consent_id binding does not match requested consent",
                    false, normalizedTraceparent, startNanos, now);
        }

        ReentrantLock stripeLock = lockFor(consentId);
        stripeLock.lock();
        try {
            PaymentIdempotencyPort.ReserveResult reserve =
                    idempotencyPort.tryReserve(clientId, idempotencyKey, fingerprint, now);
            if (reserve.status() == PaymentIdempotencyPort.ReserveStatus.PAYLOAD_CONFLICT) {
                throw deny(
                        consentId, idempotencyKey, clientId, interactionId, fingerprint, STATE_CONSUMED,
                        "IDEMPOTENCY_PAYLOAD_CONFLICT",
                        "Idempotency-Key was already used with a different payment payload",
                        true,
                        normalizedTraceparent,
                        startNanos,
                        now
                );
            }
            if (reserve.status() == PaymentIdempotencyPort.ReserveStatus.IN_PROGRESS_CONFLICT) {
                throw deny(
                        consentId, idempotencyKey, clientId, interactionId, fingerprint, STATE_AUTHORISED,
                        "IDEMPOTENCY_IN_PROGRESS",
                        "An identical idempotent payment initiation request is currently in progress",
                        true,
                        normalizedTraceparent,
                        startNanos,
                        now
                );
            }
            if (reserve.status() == PaymentIdempotencyPort.ReserveStatus.REPLAY_MATCH) {
                PaymentIdempotencyRecord existing = reserve.existingRecord();
                idempotencyPort.recordReplay(clientId, idempotencyKey, now);
                String replayAuditId = "aud-pisp-" + UUID.randomUUID();
                PaymentConsentBindingAuditRecord entry = auditPort.append(
                        replayAuditId, consentId, existing.paymentId(), idempotencyKey, clientId, interactionId,
                        PaymentConsentBindingAuditRecord.Outcome.IDEMPOTENT_REPLAY,
                        STATE_CONSUMED, STATE_CONSUMED,
                        "IDEMPOTENT_REPLAY_RETURNED", fingerprint, now
                );
                emitTelemetry(
                        consentId,
                        existing.paymentId(),
                        idempotencyKey,
                        clientId,
                        interactionId,
                        normalizedTraceparent,
                        PaymentConsentBindingAuditRecord.Outcome.IDEMPOTENT_REPLAY,
                        "IDEMPOTENT_REPLAY_RETURNED",
                        200,
                        elapsedMicros(startNanos),
                        entry.auditId(),
                        entry.entryHash(),
                        now
                );
                return new PaymentInitiationReceipt(
                        existing.paymentId(),
                        existing.consentId(),
                        existing.idempotencyKey(),
                        existing.clientId(),
                        existing.payloadFingerprint(),
                        existing.creditorAccount(),
                        existing.amount(),
                        existing.currency(),
                        existing.status(),
                        true,
                        entry.auditId(),
                        entry.sequence(),
                        entry.entryHash(),
                        existing.createdAt()
                );
            }

            boolean committed = false;
            try {
                Consent consent = consentRepository.findById(consentId).orElse(null);
                if (consent == null) {
                    throw deny(consentId, idempotencyKey, clientId, interactionId, fingerprint, STATE_UNKNOWN,
                            "CONSENT_NOT_FOUND", "Payment consent not found: " + consentId,
                            false, normalizedTraceparent, startNanos, now);
                }

                Consent refreshed = consent.expireIfNeeded(now);
                if (!refreshed.equals(consent)) {
                    consentRepository.save(refreshed);
                }
                String currentState = refreshed.status().name();
                if (refreshed.status() == ConsentStatus.EXPIRED) {
                    throw deny(consentId, idempotencyKey, clientId, interactionId, fingerprint, currentState,
                            "CONSENT_EXPIRED", "Payment consent has expired",
                            false, normalizedTraceparent, startNanos, now);
                }
                if (refreshed.status() == ConsentStatus.REVOKED) {
                    throw deny(consentId, idempotencyKey, clientId, interactionId, fingerprint, currentState,
                            "CONSENT_REVOKED", "Payment consent has been revoked",
                            false, normalizedTraceparent, startNanos, now);
                }
                if (refreshed.status() != ConsentStatus.AUTHORISED) {
                    throw deny(consentId, idempotencyKey, clientId, interactionId, fingerprint, currentState,
                            "CONSENT_NOT_AUTHORISED", "Payment consent is not authorised",
                            false, normalizedTraceparent, startNanos, now);
                }
                if (!refreshed.scope().includes(PAYMENTS_SCOPE)) {
                    throw deny(consentId, idempotencyKey, clientId, interactionId, fingerprint, currentState,
                            "CONSENT_SCOPE_INSUFFICIENT", "Consent does not grant payments initiation scope",
                            false, normalizedTraceparent, startNanos, now);
                }

                String auditId = "aud-pisp-" + UUID.randomUUID();
                String normalizedCurrency = currency.toUpperCase(Locale.ROOT);
                PaymentInitiationReceipt candidate = new PaymentInitiationReceipt(
                        "pay-" + UUID.randomUUID(),
                        consentId,
                        idempotencyKey,
                        clientId,
                        fingerprint,
                        creditorAccount,
                        request.amount(),
                        normalizedCurrency,
                        "INITIATED",
                        false,
                        auditId,
                        0L,
                        "",
                        now
                );

                PaymentInitiationBindingPort.BindResult result = bindingPort.bindAtomically(candidate);
                PaymentInitiationReceipt receipt = switch (result.status()) {
                    case BOUND -> {
                        PaymentConsentBindingAuditRecord entry = auditPort.append(
                                auditId, consentId, result.receipt().paymentId(), idempotencyKey, clientId, interactionId,
                                PaymentConsentBindingAuditRecord.Outcome.GRANTED,
                                STATE_AUTHORISED, STATE_CONSUMED,
                                "PAYMENT_CONSENT_BOUND", fingerprint, now
                        );
                        PaymentIdempotencyRecord record = new PaymentIdempotencyRecord(
                                clientId,
                                idempotencyKey,
                                consentId,
                                result.receipt().paymentId(),
                                fingerprint,
                                creditorAccount,
                                request.amount(),
                                normalizedCurrency,
                                result.receipt().status(),
                                entry.auditId(),
                                entry.entryHash(),
                                0L,
                                now,
                                now.plus(idempotencyTtl),
                                null
                        );
                        idempotencyPort.commit(clientId, idempotencyKey, reserve.reservationToken(), record);
                        committed = true;
                        emitTelemetry(
                                consentId,
                                result.receipt().paymentId(),
                                idempotencyKey,
                                clientId,
                                interactionId,
                                normalizedTraceparent,
                                PaymentConsentBindingAuditRecord.Outcome.GRANTED,
                                "PAYMENT_CONSENT_BOUND",
                                201,
                                elapsedMicros(startNanos),
                                entry.auditId(),
                                entry.entryHash(),
                                now
                        );
                        yield result.receipt().withAuditEvidence(entry.auditId(), entry.sequence(), entry.entryHash());
                    }
                    case IDEMPOTENT_REPLAY_MATCH -> {
                        PaymentConsentBindingAuditRecord entry = auditPort.append(
                                auditId, consentId, result.receipt().paymentId(), idempotencyKey, clientId, interactionId,
                                PaymentConsentBindingAuditRecord.Outcome.IDEMPOTENT_REPLAY,
                                STATE_CONSUMED, STATE_CONSUMED,
                                "IDEMPOTENT_REPLAY_RETURNED", fingerprint, now
                        );
                        PaymentIdempotencyRecord record = new PaymentIdempotencyRecord(
                                clientId,
                                idempotencyKey,
                                consentId,
                                result.receipt().paymentId(),
                                fingerprint,
                                result.receipt().creditorAccount(),
                                result.receipt().amount(),
                                result.receipt().currency(),
                                result.receipt().status(),
                                result.receipt().auditId(),
                                result.receipt().auditHash(),
                                1L,
                                result.receipt().initiatedAt(),
                                now.plus(idempotencyTtl),
                                now
                        );
                        idempotencyPort.commit(clientId, idempotencyKey, reserve.reservationToken(), record);
                        committed = true;
                        emitTelemetry(
                                consentId,
                                result.receipt().paymentId(),
                                idempotencyKey,
                                clientId,
                                interactionId,
                                normalizedTraceparent,
                                PaymentConsentBindingAuditRecord.Outcome.IDEMPOTENT_REPLAY,
                                "IDEMPOTENT_REPLAY_RETURNED",
                                200,
                                elapsedMicros(startNanos),
                                entry.auditId(),
                                entry.entryHash(),
                                now
                        );
                        yield result.receipt().asIdempotentReplay(entry.auditId(), entry.sequence(), entry.entryHash());
                    }
                    case IDEMPOTENCY_PAYLOAD_CONFLICT -> throw deny(
                            consentId, idempotencyKey, clientId, interactionId, fingerprint, STATE_CONSUMED,
                            "IDEMPOTENCY_PAYLOAD_CONFLICT",
                            "Idempotency-Key was already used with a different payment payload",
                            true,
                            normalizedTraceparent,
                            startNanos,
                            now
                    );
                    case CONSENT_ALREADY_CONSUMED -> throw deny(
                            consentId, idempotencyKey, clientId, interactionId, fingerprint, STATE_CONSUMED,
                            "CONSENT_ALREADY_CONSUMED",
                            "Single-use payment consent has already been consumed by a prior initiation",
                            false,
                            normalizedTraceparent,
                            startNanos,
                            now
                    );
                };
                return receipt;
            } finally {
                if (!committed) {
                    idempotencyPort.releaseReservation(clientId, idempotencyKey, reserve.reservationToken());
                }
            }
        } finally {
            stripeLock.unlock();
        }
    }

    @Override
    public Optional<PaymentIdempotencyRecord> getIdempotencyRecord(
            String consentId,
            String idempotencyKey,
            String clientId,
            String tokenBoundConsentId,
            String interactionId,
            String traceparent
    ) {
        String normalizedTraceparent = PaymentBindingTelemetryEvent.normalizeOrGenerateTraceparent(traceparent);
        if (!idempotencyEnabled) {
            throw new PaymentIdempotencyDisabledException(
                    "Payment initiation idempotency is disabled", normalizedTraceparent);
        }
        long startNanos = System.nanoTime();
        Instant now = clock.instant();
        String trimmedConsentId = trimOrNull(consentId);
        String trimmedClientId = trimOrNull(clientId);
        String trimmedBoundConsent = trimOrNull(tokenBoundConsentId);
        String trimmedInteraction = trimOrNull(interactionId);

        if (trimmedConsentId == null || !PaymentIdempotencyRecord.isValidKey(idempotencyKey)) {
            throw deny(trimmedConsentId, idempotencyKey, trimmedClientId, trimmedInteraction, "", STATE_UNKNOWN,
                    "INVALID_IDEMPOTENCY_KEY", "Consent ID and valid Idempotency-Key are required",
                    false, normalizedTraceparent, startNanos, now);
        }
        if (trimmedClientId == null) {
            throw deny(trimmedConsentId, idempotencyKey, null, trimmedInteraction, "", STATE_UNKNOWN,
                    "INVALID_PAYMENT_REQUEST", "Authenticated client_id claim is required for idempotency lookup",
                    false, normalizedTraceparent, startNanos, now);
        }
        if (trimmedBoundConsent == null || !trimmedConsentId.equals(trimmedBoundConsent)) {
            throw deny(trimmedConsentId, idempotencyKey, trimmedClientId, trimmedInteraction, "", STATE_UNKNOWN,
                    "CONSENT_TOKEN_MISMATCH", "Access token consent_id binding does not match requested consent",
                    false, normalizedTraceparent, startNanos, now);
        }
        return idempotencyPort.find(trimmedClientId, idempotencyKey, now)
                .filter(rec -> trimmedConsentId.equals(rec.consentId()));
    }

    private ReentrantLock lockFor(String consentId) {
        return consentLocks[Math.floorMod(consentId.hashCode(), LOCK_STRIPES)];
    }

    @Override
    public List<PaymentConsentBindingAuditRecord> getAuditTrail(String consentId) {
        return auditPort.findByConsentId(consentId);
    }

    @Override
    public List<PaymentConsentBindingAuditRecord> getAuditTrailByIdempotencyKey(String idempotencyKey) {
        return auditPort.findByIdempotencyKey(idempotencyKey);
    }

    @Override
    public boolean verifyAuditIntegrity() {
        return auditPort.verifyChainIntegrity();
    }

    @Override
    public PaymentBindingObservabilitySnapshot getObservabilityDiagnostics() {
        if (!observabilityEnabled) {
            throw new PaymentBindingObservabilityDisabledException(
                    "Payment initiation consent binding observability diagnostics are disabled");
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
    public List<PaymentBindingTelemetryEvent> getRecentFailures(String consentId, int maxItems) {
        if (!observabilityEnabled) {
            throw new PaymentBindingObservabilityDisabledException(
                    "Payment initiation consent binding observability diagnostics are disabled");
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

    private PaymentConsentBindingException deny(
            String consentId,
            String idempotencyKey,
            String clientId,
            String interactionId,
            String fingerprint,
            String preservedState,
            String reasonCode,
            String message,
            boolean conflict,
            String traceparent,
            long startNanos,
            Instant now
    ) {
        String auditId = "aud-pisp-" + UUID.randomUUID();
        PaymentConsentBindingAuditRecord entry = auditPort.append(
                auditId,
                consentId,
                null,
                idempotencyKey,
                clientId,
                interactionId,
                PaymentConsentBindingAuditRecord.Outcome.DENIED,
                preservedState,
                preservedState,
                reasonCode,
                fingerprint,
                now
        );
        emitTelemetry(
                consentId,
                null,
                idempotencyKey,
                clientId,
                interactionId,
                traceparent,
                PaymentConsentBindingAuditRecord.Outcome.DENIED,
                reasonCode,
                conflict ? 409 : 403,
                elapsedMicros(startNanos),
                auditId,
                entry.entryHash(),
                now
        );
        return new PaymentConsentBindingException(reasonCode, message, auditId, entry.entryHash(), conflict, traceparent);
    }

    private void emitTelemetry(
            String consentId,
            String paymentId,
            String idempotencyKey,
            String clientId,
            String interactionId,
            String traceparent,
            PaymentConsentBindingAuditRecord.Outcome outcome,
            String reasonCode,
            int httpStatus,
            long latencyMicros,
            String auditId,
            String auditHash,
            Instant recordedAt
    ) {
        if (!observabilityEnabled) {
            return;
        }
        PaymentBindingFailureCategory category = PaymentBindingFailureCategory.classify(reasonCode);
        PaymentBindingTelemetryEvent event = new PaymentBindingTelemetryEvent(
                "tel-pisp-" + UUID.randomUUID(),
                OPERATION_INITIATE_PAYMENT,
                consentId,
                paymentId,
                idempotencyKey,
                clientId,
                interactionId,
                traceparent,
                "",
                outcome,
                reasonCode,
                category,
                category.retryable(),
                httpStatus,
                latencyMicros,
                auditId,
                auditHash,
                recordedAt
        );
        try {
            observabilityPort.record(event);
        } catch (RuntimeException ignored) {
            // Fail-safe sink isolation: telemetry export failure must never bypass or break payment consent binding.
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
