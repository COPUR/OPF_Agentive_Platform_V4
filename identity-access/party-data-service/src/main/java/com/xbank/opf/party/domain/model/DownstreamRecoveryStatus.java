package com.xbank.opf.party.domain.model;

import java.time.Instant;
import java.util.Objects;

/**
 * Immutable snapshot of a downstream dependency's circuit breaker and recovery counters (OPF-145).
 */
public record DownstreamRecoveryStatus(
        String dependencyName,
        RecoveryCircuitState circuitState,
        int consecutiveFailures,
        long totalRecoveredCalls,
        long totalFailedClosedCalls,
        Instant circuitOpenedAt,
        Instant nextProbeAt
) {
    public DownstreamRecoveryStatus {
        if (dependencyName == null || dependencyName.isBlank()) {
            throw new IllegalArgumentException("dependencyName is required");
        }
        Objects.requireNonNull(circuitState, "circuitState is required");
        if (consecutiveFailures < 0) {
            throw new IllegalArgumentException("consecutiveFailures must be >= 0");
        }
        if (totalRecoveredCalls < 0L) {
            throw new IllegalArgumentException("totalRecoveredCalls must be >= 0");
        }
        if (totalFailedClosedCalls < 0L) {
            throw new IllegalArgumentException("totalFailedClosedCalls must be >= 0");
        }
    }
}
