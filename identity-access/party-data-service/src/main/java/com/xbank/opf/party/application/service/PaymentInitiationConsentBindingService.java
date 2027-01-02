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
import com.xbank.opf.party.domain.model.PaymentInitiationBindingRequest;
import com.xbank.opf.party.domain.model.PaymentInitiationReceipt;
import com.xbank.opf.party.domain.model.PaymentInputValidationDisabledException;
import com.xbank.opf.party.domain.model.PaymentInputValidationPolicy;
import com.xbank.opf.party.domain.model.PaymentInputValidationReport;
import com.xbank.opf.party.domain.model.PaymentInputValidator;
import com.xbank.opf.party.domain.model.PaymentInputViolation;
import com.xbank.opf.party.domain.port.out.ConsentRepositoryPort;
import com.xbank.opf.party.domain.port.out.PaymentBindingObservabilityPort;
import com.xbank.opf.party.domain.port.out.PaymentConsentBindingAuditPort;
import com.xbank.opf.party.domain.port.out.PaymentInitiationBindingPort;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Single-domain hexagonal application service enforcing Open Finance single-use payment consent binding,
 * client-scoped idempotency replay/conflict detection, tamper-evident SHA-256 hash-chained
 * state-transition compliance auditing, bounded operational observability telemetry with fail-safe
 * sink isolation, and O(n) pre-I/O payment input validation (OPF-131 / OPF-136 / OPF-148 / OPF-155).
 */
public class PaymentInitiationConsentBindingService implements BindPaymentInitiationConsentUseCase {

    private static final ConsentScope PAYMENTS_SCOPE = ConsentScope.parseRequired("payments");
    private static final String STATE_UNKNOWN = "UNKNOWN";
    private static final String STATE_AUTHORISED = ConsentStatus.AUTHORISED.name();
    private static final String STATE_CONSUMED = "CONSUMED";
    private static final String OPERATION_INITIATE_PAYMENT = "INITIATE_PAYMENT";
    private static final String OPERATION_VALIDATE_INPUT = "VALIDATE_PAYMENT_INPUT";
    private static final int DEFAULT_MAX_RECENT_FAILURES = 50;
    private static final int HARD_MAX_RECENT_FAILURES = 500;
    private static final double DEFAULT_ALERT_DENIAL_RATE = 0.25d;
    private static final int DEFAULT_MIN_ALERT_SAMPLES = 4;

    private final ConsentRepositoryPort consentRepository;
    private final PaymentInitiationBindingPort bindingPort;
    private final PaymentConsentBindingAuditPort auditPort;
    private final PaymentBindingObservabilityPort observabilityPort;
    private final Clock clock;
    private final boolean observabilityEnabled;
    private final int maxRecentFailures;
    private final double alertDenialRateThreshold;
    private final int minAlertSamples;
    private final PaymentInputValidationPolicy inputValidationPolicy;
    private final PaymentInputValidator inputValidator;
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
                clock,
                true,
                DEFAULT_MAX_RECENT_FAILURES,
                DEFAULT_ALERT_DENIAL_RATE,
                DEFAULT_MIN_ALERT_SAMPLES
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
                clock,
                true,
                DEFAULT_MAX_RECENT_FAILURES,
                DEFAULT_ALERT_DENIAL_RATE,
                DEFAULT_MIN_ALERT_SAMPLES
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
                clock,
                observabilityEnabled,
                maxRecentFailures,
                alertDenialRateThreshold,
                minAlertSamples,
                PaymentInputValidationPolicy.defaults()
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
            int minAlertSamples,
            PaymentInputValidationPolicy inputValidationPolicy
    ) {
        this.consentRepository = Objects.requireNonNull(consentRepository, "consentRepository is required");
        this.bindingPort = Objects.requireNonNull(bindingPort, "bindingPort is required");
        this.auditPort = Objects.requireNonNull(auditPort, "auditPort is required");
        this.observabilityPort = Objects.requireNonNull(observabilityPort, "observabilityPort is required");
        this.clock = Objects.requireNonNull(clock, "clock is required");
        this.inputValidationPolicy = Objects.requireNonNull(inputValidationPolicy, "inputValidationPolicy is required");
        this.inputValidator = new PaymentInputValidator(this.inputValidationPolicy);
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

        if (idempotencyKey == null) {
            throw deny(consentId, null, clientId, interactionId, fingerprint, STATE_UNKNOWN,
                    "IDEMPOTENCY_KEY_REQUIRED", "Idempotency-Key header is required for payment initiation",
                    false, normalizedTraceparent, startNanos, now);
        }
        if (inputValidationPolicy.enabled()) {
            validateInitiateInputsOrDeny(request, consentId, idempotencyKey, clientId, interactionId,
                    fingerprint, normalizedTraceparent, startNanos, now);
        } else if (consentId == null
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
        PaymentInitiationReceipt candidate = new PaymentInitiationReceipt(
                "pay-" + UUID.randomUUID(),
                consentId,
                idempotencyKey,
                clientId,
                fingerprint,
                creditorAccount.toUpperCase(Locale.ROOT),
                request.amount(),
                currency.toUpperCase(Locale.ROOT),
                "INITIATED",
                false,
                auditId,
                0L,
                "",
                now
        );

        PaymentInitiationBindingPort.BindResult result = bindingPort.bindAtomically(candidate);
        return switch (result.status()) {
            case BOUND -> {
                PaymentConsentBindingAuditRecord entry = auditPort.append(
                        auditId, consentId, result.receipt().paymentId(), idempotencyKey, clientId, interactionId,
                        PaymentConsentBindingAuditRecord.Outcome.GRANTED,
                        STATE_AUTHORISED, STATE_CONSUMED,
                        "PAYMENT_CONSENT_BOUND", fingerprint, now
                );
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
    }

    @Override
    public List<PaymentConsentBindingAuditRecord> getAuditTrail(String consentId) {
        if (inputValidationPolicy.enabled()) {
            PaymentInputViolation violation = inputValidator.validateConsentId(consentId, false).orElse(null);
            if (violation != null) {
                throw new IllegalArgumentException(violation.message());
            }
        }
        return auditPort.findByConsentId(trimOrNull(consentId));
    }

    @Override
    public List<PaymentConsentBindingAuditRecord> getAuditTrailByIdempotencyKey(String idempotencyKey) {
        if (inputValidationPolicy.enabled()) {
            PaymentInputViolation violation = inputValidator.validateIdempotencyKey(idempotencyKey, false).orElse(null);
            if (violation != null) {
                throw new IllegalArgumentException(violation.message());
            }
        }
        return auditPort.findByIdempotencyKey(trimOrNull(idempotencyKey));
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
        if (inputValidationPolicy.enabled()) {
            PaymentInputViolation violation = inputValidator.validateConsentId(consentId, false).orElse(null);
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
    public PaymentInputValidationReport validatePaymentInput(PaymentInitiationBindingRequest request) {
        if (!inputValidationPolicy.enabled()) {
            throw new PaymentInputValidationDisabledException(
                    "Payment initiation input validation preflight is disabled");
        }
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
        String clientId = trimOrNull(request.clientId());
        String boundConsentId = trimOrNull(request.tokenBoundConsentId());
        String interactionId = trimOrNull(request.interactionId());
        String fingerprint = request.payloadFingerprint();

        List<PaymentInputViolation> violations = inputValidator.validatePreflight(request);
        boolean consentIdValid = violations.stream().noneMatch(v -> "consentId".equals(v.field()));
        if (consentIdValid && (boundConsentId == null || !consentId.equals(boundConsentId))) {
            throw deny(consentId, idempotencyKey, clientId, interactionId, fingerprint, STATE_UNKNOWN,
                    "CONSENT_TOKEN_MISMATCH", "Access token consent_id binding does not match requested consent",
                    false, normalizedTraceparent, startNanos, now);
        }

        String safeConsentId = PaymentInputValidator.sanitizeForAudit(consentId);
        String safeIdemKey = PaymentInputValidator.sanitizeForAudit(idempotencyKey);
        String safeInteractionId = PaymentInputValidator.sanitizeForAudit(interactionId);

        if (!violations.isEmpty()) {
            String primaryCode = violations.get(0).code();
            String auditId = "aud-pisp-" + UUID.randomUUID();
            PaymentConsentBindingAuditRecord entry = auditPort.append(
                    auditId,
                    safeConsentId,
                    null,
                    safeIdemKey,
                    clientId,
                    safeInteractionId,
                    PaymentConsentBindingAuditRecord.Outcome.DENIED,
                    STATE_UNKNOWN,
                    STATE_UNKNOWN,
                    primaryCode,
                    fingerprint,
                    now
            );
            emitTelemetry(
                    OPERATION_VALIDATE_INPUT,
                    safeConsentId,
                    null,
                    safeIdemKey,
                    clientId,
                    safeInteractionId,
                    normalizedTraceparent,
                    PaymentConsentBindingAuditRecord.Outcome.DENIED,
                    primaryCode,
                    400,
                    elapsedMicros(startNanos),
                    entry.auditId(),
                    entry.entryHash(),
                    now
            );
            return PaymentInputValidationReport.invalid(
                    consentId,
                    violations,
                    entry.auditId(),
                    entry.entryHash(),
                    normalizedTraceparent,
                    now
            );
        }

        String maskedIban = PaymentInputValidator.maskIban(request.creditorAccount());
        String normalizedCurrency = request.currency().trim().toUpperCase(Locale.ROOT);
        String auditId = "aud-pisp-" + UUID.randomUUID();
        PaymentConsentBindingAuditRecord entry = auditPort.append(
                auditId,
                consentId,
                null,
                idempotencyKey,
                clientId,
                safeInteractionId,
                PaymentConsentBindingAuditRecord.Outcome.GRANTED,
                STATE_UNKNOWN,
                STATE_UNKNOWN,
                "PAYMENT_INPUT_VALID",
                fingerprint,
                now
        );
        emitTelemetry(
                OPERATION_VALIDATE_INPUT,
                consentId,
                null,
                idempotencyKey,
                clientId,
                safeInteractionId,
                normalizedTraceparent,
                PaymentConsentBindingAuditRecord.Outcome.GRANTED,
                "PAYMENT_INPUT_VALID",
                200,
                elapsedMicros(startNanos),
                entry.auditId(),
                entry.entryHash(),
                now
        );
        return PaymentInputValidationReport.valid(
                consentId,
                maskedIban,
                normalizedCurrency,
                fingerprint,
                entry.auditId(),
                entry.entryHash(),
                normalizedTraceparent,
                now
        );
    }

    private void validateInitiateInputsOrDeny(
            PaymentInitiationBindingRequest request,
            String trimmedConsentId,
            String trimmedIdemKey,
            String clientId,
            String interactionId,
            String fingerprint,
            String normalizedTraceparent,
            long startNanos,
            Instant now
    ) {
        PaymentInputViolation v = inputValidator.validateIdempotencyKey(request.idempotencyKey(), true).orElse(null);
        if (v == null) {
            v = inputValidator.validateConsentId(request.consentId(), true).orElse(null);
        }
        if (v == null && clientId == null) {
            v = new PaymentInputViolation("clientId", "INVALID_PAYMENT_REQUEST", "Authenticated client ID is required");
        }
        if (v == null) {
            v = inputValidator.validateCreditorAccount(request.creditorAccount(), true).orElse(null);
        }
        if (v == null) {
            v = inputValidator.validateAmount(request.amount(), true).orElse(null);
        }
        if (v == null) {
            v = inputValidator.validateCurrency(request.currency(), true).orElse(null);
        }
        if (v == null) {
            v = inputValidator.validateInteractionId(request.interactionId()).orElse(null);
        }
        if (v == null) {
            v = inputValidator.validateTraceparent(request.traceparent()).orElse(null);
        }
        if (v != null) {
            throw deny(trimmedConsentId, trimmedIdemKey, clientId, interactionId, fingerprint, STATE_UNKNOWN,
                    v.code(), v.message(), false, normalizedTraceparent, startNanos, now);
        }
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
        String safeConsentId = PaymentInputValidator.sanitizeForAudit(consentId);
        String safeIdemKey = PaymentInputValidator.sanitizeForAudit(idempotencyKey);
        String safeInteractionId = PaymentInputValidator.sanitizeForAudit(interactionId);
        String auditId = "aud-pisp-" + UUID.randomUUID();
        PaymentConsentBindingAuditRecord entry = auditPort.append(
                auditId,
                safeConsentId,
                null,
                safeIdemKey,
                clientId,
                safeInteractionId,
                PaymentConsentBindingAuditRecord.Outcome.DENIED,
                preservedState,
                preservedState,
                reasonCode,
                fingerprint,
                now
        );
        emitTelemetry(
                OPERATION_INITIATE_PAYMENT,
                safeConsentId,
                null,
                safeIdemKey,
                clientId,
                safeInteractionId,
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
        emitTelemetry(
                OPERATION_INITIATE_PAYMENT,
                consentId,
                paymentId,
                idempotencyKey,
                clientId,
                interactionId,
                traceparent,
                outcome,
                reasonCode,
                httpStatus,
                latencyMicros,
                auditId,
                auditHash,
                recordedAt
        );
    }

    private void emitTelemetry(
            String operation,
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
                operation,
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
