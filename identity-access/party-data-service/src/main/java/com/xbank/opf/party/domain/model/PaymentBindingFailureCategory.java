package com.xbank.opf.party.domain.model;

/**
 * Deterministic failure taxonomy for Open Finance payment initiation consent binding,
 * idempotency verification, and single-use replay protection observability (OPF-148 / OPF-151).
 */
public enum PaymentBindingFailureCategory {
    NONE(200, false),
    AUTH_FAILURE(403, false),
    CONSENT_STATE_FAILURE(403, false),
    SCOPE_VIOLATION(403, false),
    REPLAY_VIOLATION(403, false),
    CONCURRENCY_CONFLICT(409, true),
    IDEMPOTENCY_CONFLICT(409, false),
    VALIDATION_FAILURE(403, false),
    RESOURCE_NOT_FOUND(404, false),
    SYSTEM_FAILURE(503, true);

    private final int httpStatus;
    private final boolean retryable;

    PaymentBindingFailureCategory(int httpStatus, boolean retryable) {
        this.httpStatus = httpStatus;
        this.retryable = retryable;
    }

    public int httpStatus() {
        return httpStatus;
    }

    public boolean retryable() {
        return retryable;
    }

    public static PaymentBindingFailureCategory classify(String reasonCode) {
        if (reasonCode == null || reasonCode.isBlank()) {
            return VALIDATION_FAILURE;
        }
        return switch (reasonCode.trim()) {
            case "PAYMENT_CONSENT_BOUND", "IDEMPOTENT_REPLAY_RETURNED" -> NONE;
            case "CONSENT_TOKEN_MISMATCH" -> AUTH_FAILURE;
            case "CONSENT_NOT_FOUND",
                 "CONSENT_EXPIRED",
                 "CONSENT_REVOKED",
                 "CONSENT_NOT_AUTHORISED" -> CONSENT_STATE_FAILURE;
            case "CONSENT_SCOPE_INSUFFICIENT" -> SCOPE_VIOLATION;
            case "CONSENT_ALREADY_CONSUMED" -> REPLAY_VIOLATION;
            case "IDEMPOTENCY_IN_PROGRESS" -> CONCURRENCY_CONFLICT;
            case "IDEMPOTENCY_PAYLOAD_CONFLICT" -> IDEMPOTENCY_CONFLICT;
            case "IDEMPOTENCY_KEY_REQUIRED",
                 "INVALID_IDEMPOTENCY_KEY",
                 "INVALID_PAYMENT_REQUEST",
                 "INVALID_DIAGNOSTIC_LIMIT" -> VALIDATION_FAILURE;
            case "IDEMPOTENCY_RECORD_NOT_FOUND" -> RESOURCE_NOT_FOUND;
            default -> SYSTEM_FAILURE;
        };
    }
}
