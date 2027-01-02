package com.xbank.opf.party.domain.model;

/**
 * Immutable single-field payment input validation violation produced deterministically by
 * {@link PaymentInputValidator} without mutating domain state (OPF-155).
 */
public record PaymentInputViolation(
        String field,
        String code,
        String message
) {
    public PaymentInputViolation {
        if (field == null || field.isBlank()) {
            throw new IllegalArgumentException("field is required");
        }
        if (code == null || code.isBlank()) {
            throw new IllegalArgumentException("code is required");
        }
        if (message == null || message.isBlank()) {
            throw new IllegalArgumentException("message is required");
        }
        field = field.trim();
        code = code.trim();
        message = message.trim();
    }
}
