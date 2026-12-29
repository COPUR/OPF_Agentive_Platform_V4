package com.xbank.opf.party.domain.model;

import java.time.Instant;
import java.util.Objects;

/**
 * Immutable decision record for Open Finance consent scope and token enforcement (OPF-86).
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
        DENIED
    }

    public ConsentScopeEnforcementDecision {
        Objects.requireNonNull(outcome, "outcome is required");
        Objects.requireNonNull(reasonCode, "reasonCode is required");
        Objects.requireNonNull(evaluatedAt, "evaluatedAt is required");
    }

    public static ConsentScopeEnforcementDecision granted(
            String consentId,
            String requestedScope,
            String grantedScope,
            String clientId,
            String interactionId,
            Instant evaluatedAt
    ) {
        return new ConsentScopeEnforcementDecision(
                Outcome.GRANTED,
                "GRANTED",
                consentId,
                requestedScope,
                grantedScope,
                clientId,
                interactionId,
                evaluatedAt
        );
    }

    public static ConsentScopeEnforcementDecision denied(
            String reasonCode,
            String consentId,
            String requestedScope,
            String grantedScope,
            String clientId,
            String interactionId,
            Instant evaluatedAt
    ) {
        return new ConsentScopeEnforcementDecision(
                Outcome.DENIED,
                reasonCode,
                consentId,
                requestedScope,
                grantedScope,
                clientId,
                interactionId,
                evaluatedAt
        );
    }
}
