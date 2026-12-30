package com.xbank.opf.party.domain.model;

import java.time.Instant;
import java.util.Objects;

/**
 * Immutable compliance audit record emitted for every payment consent binding or replay rejection event.
 */
public record PaymentConsentBindingAuditRecord(
        String auditId,
        Outcome outcome,
        String reasonCode,
        String consentId,
        String paymentId,
        String idempotencyKey,
        String clientId,
        String interactionId,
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
