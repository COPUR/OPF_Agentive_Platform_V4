package com.xbank.opf.party.domain.model;

import java.time.Instant;
import java.util.Objects;

/**
 * Immutable compliance audit record emitted for every consent scope authorization check (granted or denied).
 */
public record ConsentScopeAuditRecord(
        String auditId,
        ConsentScopeEnforcementDecision.Outcome outcome,
        String reasonCode,
        String consentId,
        String requestedScope,
        String grantedScope,
        String clientId,
        String interactionId,
        Instant recordedAt
) {
    public ConsentScopeAuditRecord {
        Objects.requireNonNull(auditId, "auditId is required");
        Objects.requireNonNull(outcome, "outcome is required");
        Objects.requireNonNull(reasonCode, "reasonCode is required");
        Objects.requireNonNull(recordedAt, "recordedAt is required");
    }

    public static ConsentScopeAuditRecord fromDecision(String auditId, ConsentScopeEnforcementDecision decision) {
        return new ConsentScopeAuditRecord(
                auditId,
                decision.outcome(),
                decision.reasonCode(),
                decision.consentId(),
                decision.requestedScope(),
                decision.grantedScope(),
                decision.clientId(),
                decision.interactionId(),
                decision.evaluatedAt()
        );
    }
}
