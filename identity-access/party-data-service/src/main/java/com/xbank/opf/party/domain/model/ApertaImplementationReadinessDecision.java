package com.xbank.opf.party.domain.model;

import java.time.Instant;
import java.util.Objects;

/**
 * Immutable decision record produced when a Project Aperta backlog card is refined (OPF-77).
 */
public record ApertaImplementationReadinessDecision(
        String decisionId,
        String cardId,
        ApertaSpecificationStatus specificationStatus,
        boolean implementationPermitted,
        String decisionCode,
        String rationale,
        String auditHash,
        Instant evaluatedAt
) {
    public ApertaImplementationReadinessDecision {
        Objects.requireNonNull(decisionId, "decisionId must not be null");
        Objects.requireNonNull(cardId, "cardId must not be null");
        Objects.requireNonNull(specificationStatus, "specificationStatus must not be null");
        Objects.requireNonNull(decisionCode, "decisionCode must not be null");
        Objects.requireNonNull(rationale, "rationale must not be null");
        Objects.requireNonNull(auditHash, "auditHash must not be null");
        Objects.requireNonNull(evaluatedAt, "evaluatedAt must not be null");
    }
}
