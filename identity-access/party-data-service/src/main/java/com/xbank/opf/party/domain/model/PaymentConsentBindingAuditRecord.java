package com.xbank.opf.party.domain.model;

import java.time.Instant;
import java.util.Objects;

/**
 * Immutable compliance audit record captured for every granted, replayed, or denied payment consent binding (OPF-131).
 */
public record PaymentConsentBindingAuditRecord(
        String auditId,
        String consentId,
        String idempotencyKey,
        String clientId,
        String interactionId,
        Outcome outcome,
        String reasonCode,
        String payloadFingerprint,
        Instant recordedAt
) {
    public enum Outcome {
        GRANTED,
        IDEMPOTENT_REPLAY,
        DENIED
    }

    public PaymentConsentBindingAuditRecord {
        Objects.requireNonNull(auditId, "auditId is required");
        Objects.requireNonNull(outcome, "outcome is required");
        Objects.requireNonNull(reasonCode, "reasonCode is required");
        Objects.requireNonNull(recordedAt, "recordedAt is required");
    }
}
