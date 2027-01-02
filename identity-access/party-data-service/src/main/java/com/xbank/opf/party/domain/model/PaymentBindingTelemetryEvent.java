package com.xbank.opf.party.domain.model;

import java.security.SecureRandom;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * Immutable redacted telemetry event capturing an Open Finance payment initiation consent binding,
 * idempotent replay, or fail-closed rejection with W3C Trace Context correlation and zero IBAN/credential leakage (OPF-148).
 */
public record PaymentBindingTelemetryEvent(
        String eventId,
        String operation,
        String consentId,
        String paymentId,
        String idempotencyKey,
        String clientId,
        String interactionId,
        String traceparent,
        String traceId,
        PaymentConsentBindingAuditRecord.Outcome outcome,
        String reasonCode,
        PaymentBindingFailureCategory failureCategory,
        boolean retryable,
        int httpStatus,
        long latencyMicros,
        String auditId,
        String auditHash,
        Instant recordedAt
) {
    private static final Pattern W3C_TRACEPARENT_PATTERN =
            Pattern.compile("^00-[0-9a-f]{32}-[0-9a-f]{16}-[0-9a-f]{2}$");
    private static final String ZERO_TRACE_ID = "0".repeat(32);
    private static final String ZERO_SPAN_ID = "0".repeat(16);
    private static final int MAX_SAFE_CORRELATION_LENGTH = 128;
    private static final SecureRandom RNG = new SecureRandom();

    public PaymentBindingTelemetryEvent {
        Objects.requireNonNull(eventId, "eventId is required");
        Objects.requireNonNull(operation, "operation is required");
        Objects.requireNonNull(outcome, "outcome is required");
        Objects.requireNonNull(reasonCode, "reasonCode is required");
        Objects.requireNonNull(failureCategory, "failureCategory is required");
        Objects.requireNonNull(recordedAt, "recordedAt is required");
        if (latencyMicros < 0L) {
            throw new IllegalArgumentException("latencyMicros must be >= 0");
        }
        consentId = redactSensitive(consentId);
        paymentId = redactSensitive(paymentId);
        idempotencyKey = redactSensitive(idempotencyKey);
        clientId = redactSensitive(clientId);
        interactionId = redactSensitive(interactionId);
        traceparent = normalizeOrGenerateTraceparent(traceparent);
        traceId = extractTraceId(traceparent);
        auditId = auditId == null ? "" : auditId.trim();
        auditHash = auditHash == null ? "" : auditHash.trim();
    }

    public static boolean isValidTraceparent(String candidate) {
        if (candidate == null) {
            return false;
        }
        String trimmed = candidate.trim().toLowerCase(Locale.ROOT);
        if (!W3C_TRACEPARENT_PATTERN.matcher(trimmed).matches()) {
            return false;
        }
        String tracePart = trimmed.substring(3, 35);
        String spanPart = trimmed.substring(36, 52);
        return !ZERO_TRACE_ID.equals(tracePart) && !ZERO_SPAN_ID.equals(spanPart);
    }

    public static String normalizeOrGenerateTraceparent(String candidate) {
        if (isValidTraceparent(candidate)) {
            return candidate.trim().toLowerCase(Locale.ROOT);
        }
        byte[] traceBytes = new byte[16];
        byte[] spanBytes = new byte[8];
        do {
            RNG.nextBytes(traceBytes);
        } while (isAllZero(traceBytes));
        do {
            RNG.nextBytes(spanBytes);
        } while (isAllZero(spanBytes));
        HexFormat hex = HexFormat.of();
        return "00-" + hex.formatHex(traceBytes) + "-" + hex.formatHex(spanBytes) + "-01";
    }

    public static String extractTraceId(String traceparent) {
        if (!isValidTraceparent(traceparent)) {
            return "";
        }
        return traceparent.trim().toLowerCase(Locale.ROOT).substring(3, 35);
    }

    public static String redactSensitive(String raw) {
        if (raw == null) {
            return null;
        }
        String trimmed = raw.trim();
        if (trimmed.length() > MAX_SAFE_CORRELATION_LENGTH) {
            return "[REDACTED]";
        }
        String lower = trimmed.toLowerCase(Locale.ROOT);
        if (lower.startsWith("bearer ")
                || lower.startsWith("dpop ")
                || trimmed.startsWith("eyJ")
                || lower.contains("token=")
                || lower.contains("secret=")
                || lower.contains("password=")) {
            return "[REDACTED]";
        }
        return trimmed;
    }

    private static boolean isAllZero(byte[] bytes) {
        for (byte b : bytes) {
            if (b != 0) {
                return false;
            }
        }
        return true;
    }
}
