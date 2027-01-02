package com.xbank.opf.party.domain.model;

import java.util.Objects;

/**
 * Fail-closed exception raised when bounded recovery for a downstream dependency fails
 * (retries exhausted, circuit breaker open, or audit persistence unavailable) (OPF-145).
 */
public class ConsentScopeRecoveryUnavailableException extends ConsentScopeEnforcementException {

    private final String dependencyName;
    private final int attemptsExecuted;
    private final RecoveryCircuitState circuitState;
    private final long retryAfterSeconds;

    public ConsentScopeRecoveryUnavailableException(
            String reasonCode,
            String message,
            String auditId,
            String entryHash,
            String dependencyName,
            int attemptsExecuted,
            RecoveryCircuitState circuitState,
            long retryAfterSeconds
    ) {
        super(reasonCode, message, auditId, entryHash);
        if (dependencyName == null || dependencyName.isBlank()) {
            throw new IllegalArgumentException("dependencyName is required");
        }
        this.dependencyName = dependencyName.trim();
        this.attemptsExecuted = Math.max(0, attemptsExecuted);
        this.circuitState = Objects.requireNonNull(circuitState, "circuitState is required");
        this.retryAfterSeconds = Math.max(1L, retryAfterSeconds);
    }

    public String dependencyName() {
        return dependencyName;
    }

    public int attemptsExecuted() {
        return attemptsExecuted;
    }

    public RecoveryCircuitState circuitState() {
        return circuitState;
    }

    public long retryAfterSeconds() {
        return retryAfterSeconds;
    }
}
