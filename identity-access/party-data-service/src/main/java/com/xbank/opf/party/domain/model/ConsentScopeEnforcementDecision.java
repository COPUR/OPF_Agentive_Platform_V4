package com.xbank.opf.party.domain.model;

import java.time.Instant;
import java.util.Objects;

/**
 * Immutable decision produced by Open Finance consent scope and fail-closed token enforcement (OPF-134).
 */
public record ConsentScopeEnforcementDecision(
        Outcome outcome,
        String reasonCode,
        String consentId,
        String requestedScope,
        String grantedScope,
        String clientId,
        String interactionId,
        Instant evaluatedAt
) {
    public enum Outcome {
        GRANTED,
        IDEMPOTENT_REPLAY,
        DENIED
    }

    public ConsentScopeEnforcementDecision {
        Objects.requireNonNull(outcome, "outcome is required");
        Objects.requireNonNull(reasonCode, "reasonCode is required");
        Objects.requireNonNull(evaluatedAt, "evaluatedAt is required");
    }
}
