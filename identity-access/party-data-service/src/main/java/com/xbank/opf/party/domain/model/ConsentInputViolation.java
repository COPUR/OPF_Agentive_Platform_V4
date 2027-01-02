package com.xbank.opf.party.domain.model;

/**
 * Immutable single-field input validation violation produced deterministically by
 * {@link ConsentInputValidator} without mutating domain state (OPF-154).
 */
public record ConsentInputViolation(
        String field,
        String code,
        String message
) {
    public ConsentInputViolation {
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
