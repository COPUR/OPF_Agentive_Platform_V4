package com.xbank.opf.party.domain.model;

import java.time.Duration;

/**
 * Immutable bounded retry and circuit-breaker policy for transient downstream failure recovery
 * during Open Finance consent scope enforcement (OPF-145).
 */
public record ConsentRecoveryPolicy(
        int maxAttempts,
        int circuitFailureThreshold,
        Duration circuitOpenDuration,
        int halfOpenMaxProbes
) {
    public static final int MIN_ATTEMPTS = 1;
    public static final int MAX_ATTEMPTS = 5;
    public static final int MIN_FAILURE_THRESHOLD = 1;
    public static final int MAX_FAILURE_THRESHOLD = 20;
    public static final long MAX_OPEN_DURATION_SECONDS = 300L;
    public static final int MIN_HALF_OPEN_PROBES = 1;
    public static final int MAX_HALF_OPEN_PROBES = 5;

    public ConsentRecoveryPolicy {
        if (maxAttempts < MIN_ATTEMPTS || maxAttempts > MAX_ATTEMPTS) {
            throw new IllegalArgumentException(
                    "maxAttempts must be between " + MIN_ATTEMPTS + " and " + MAX_ATTEMPTS);
        }
        if (circuitFailureThreshold < MIN_FAILURE_THRESHOLD || circuitFailureThreshold > MAX_FAILURE_THRESHOLD) {
            throw new IllegalArgumentException(
                    "circuitFailureThreshold must be between " + MIN_FAILURE_THRESHOLD + " and " + MAX_FAILURE_THRESHOLD);
        }
        if (circuitOpenDuration == null
                || circuitOpenDuration.isZero()
                || circuitOpenDuration.isNegative()
                || circuitOpenDuration.toSeconds() > MAX_OPEN_DURATION_SECONDS) {
            throw new IllegalArgumentException(
                    "circuitOpenDuration must be positive and <= " + MAX_OPEN_DURATION_SECONDS + " seconds");
        }
        if (halfOpenMaxProbes < MIN_HALF_OPEN_PROBES || halfOpenMaxProbes > MAX_HALF_OPEN_PROBES) {
            throw new IllegalArgumentException(
                    "halfOpenMaxProbes must be between " + MIN_HALF_OPEN_PROBES + " and " + MAX_HALF_OPEN_PROBES);
        }
    }

    public static ConsentRecoveryPolicy defaults() {
        return new ConsentRecoveryPolicy(3, 3, Duration.ofSeconds(30), 1);
    }
}
