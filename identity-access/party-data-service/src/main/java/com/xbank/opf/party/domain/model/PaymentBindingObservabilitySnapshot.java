package com.xbank.opf.party.domain.model;

import java.time.Instant;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Bounded operational diagnostics snapshot summarizing Open Finance payment initiation consent
 * binding outcomes, idempotent replays, single-use replay violations, payload conflicts,
 * latency percentiles, audit integrity, and telemetry sink health (OPF-148).
 */
public record PaymentBindingObservabilitySnapshot(
        String healthStatus,
        boolean auditChainVerified,
        long totalRequests,
        long grantedCount,
        long idempotentReplayCount,
        long deniedCount,
        long replayViolationCount,
        long conflictCount,
        double denialRate,
        long maxLatencyMicros,
        long p95LatencyMicros,
        long telemetrySinkFailures,
        Map<String, Long> reasonCodeCounts,
        Map<String, Long> failureCategoryCounts,
        List<PaymentBindingTelemetryEvent> recentFailures,
        Instant capturedAt
) {
    public static final String HEALTH_HEALTHY = "HEALTHY";
    public static final String HEALTH_DEGRADED = "DEGRADED";
    public static final String HEALTH_CRITICAL = "CRITICAL";

    public PaymentBindingObservabilitySnapshot {
        Objects.requireNonNull(healthStatus, "healthStatus is required");
        Objects.requireNonNull(capturedAt, "capturedAt is required");
        reasonCodeCounts = reasonCodeCounts == null
                ? Map.of()
                : Collections.unmodifiableMap(new LinkedHashMap<>(reasonCodeCounts));
        failureCategoryCounts = failureCategoryCounts == null
                ? Map.of()
                : Collections.unmodifiableMap(new LinkedHashMap<>(failureCategoryCounts));
        recentFailures = recentFailures == null ? List.of() : List.copyOf(recentFailures);
    }

    public static String evaluateHealthStatus(
            boolean auditChainVerified,
            long totalRequests,
            double denialRate,
            double alertDenialRateThreshold,
            int minAlertSamples,
            long telemetrySinkFailures
    ) {
        if (!auditChainVerified) {
            return HEALTH_CRITICAL;
        }
        if (telemetrySinkFailures > 0L) {
            return HEALTH_DEGRADED;
        }
        if (totalRequests >= minAlertSamples && denialRate >= alertDenialRateThreshold) {
            return HEALTH_DEGRADED;
        }
        return HEALTH_HEALTHY;
    }
}
