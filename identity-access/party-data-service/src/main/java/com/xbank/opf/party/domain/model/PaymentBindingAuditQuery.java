package com.xbank.opf.party.domain.model;

/**
 * Immutable bounded query criteria for filtering and cursor-paginating Open Finance PISP
 * payment initiation consent binding compliance audit trails (OPF-153).
 */
public record PaymentBindingAuditQuery(
        String consentId,
        PaymentConsentBindingAuditRecord.Outcome outcome,
        String idempotencyKey,
        String interactionId,
        Long afterSequence,
        int limit
) {
    public static final int DEFAULT_LIMIT = 50;
    public static final int HARD_MAX_LIMIT = 500;

    public PaymentBindingAuditQuery {
        if (consentId == null || consentId.isBlank()) {
            throw new IllegalArgumentException("consentId is required");
        }
        consentId = consentId.trim();
        idempotencyKey = (idempotencyKey == null || idempotencyKey.isBlank()) ? null : idempotencyKey.trim();
        interactionId = (interactionId == null || interactionId.isBlank()) ? null : interactionId.trim();
        if (afterSequence != null && afterSequence < 0L) {
            throw new IllegalArgumentException("afterSequence must be >= 0");
        }
        if (limit < 1 || limit > HARD_MAX_LIMIT) {
            throw new IllegalArgumentException("limit must be between 1 and " + HARD_MAX_LIMIT);
        }
    }
}
