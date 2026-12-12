package com.xbank.opf.patterns.observability;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;

/**
 * Immutable OpenTelemetry-compatible span summary carrying redacted metadata and no raw PII.
 */
public record OtelSpanRecord(
        String traceId,
        String spanId,
        String modelRoute,
        long latencyMs,
        boolean success,
        BigDecimal costUsd,
        String sanitizedSummary,
        Instant recordedAt
) {
    public OtelSpanRecord {
        if (traceId == null || traceId.isBlank()) {
            throw new IllegalArgumentException("traceId is required");
        }
        if (spanId == null || spanId.isBlank()) {
            throw new IllegalArgumentException("spanId is required");
        }
        if (modelRoute == null || modelRoute.isBlank()) {
            throw new IllegalArgumentException("modelRoute is required");
        }
        if (latencyMs < 0) {
            throw new IllegalArgumentException("latencyMs must be >= 0");
        }
        Objects.requireNonNull(costUsd, "costUsd is required");
        Objects.requireNonNull(recordedAt, "recordedAt is required");
        sanitizedSummary = sanitizedSummary == null ? "" : sanitizedSummary;
    }
}
