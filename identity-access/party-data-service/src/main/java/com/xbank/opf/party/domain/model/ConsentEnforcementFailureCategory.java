package com.xbank.opf.party.domain.model;

/**
 * Deterministic failure taxonomy for Open Finance consent scope validation, fail-closed token
 * enforcement observability, idempotency conflict classification, and input validation (OPF-147, OPF-149, OPF-154).
 */
public enum ConsentEnforcementFailureCategory {
    NONE(200, false),
    AUTH_FAILURE(403, false),
    CONSENT_STATE_FAILURE(403, false),
    SCOPE_VIOLATION(403, false),
    CONCURRENCY_CONFLICT(409, true),
    IDEMPOTENCY_CONFLICT(409, false),
    VALIDATION_FAILURE(403, false),
    RESOURCE_NOT_FOUND(404, false),
    SYSTEM_FAILURE(503, true);

    private final int httpStatus;
    private final boolean retryable;

    ConsentEnforcementFailureCategory(int httpStatus, boolean retryable) {
        this.httpStatus = httpStatus;
        this.retryable = retryable;
    }

    public int httpStatus() {
        return httpStatus;
    }

    public boolean retryable() {
        return retryable;
    }

    public static ConsentEnforcementFailureCategory classify(String reasonCode) {
        if (reasonCode == null || reasonCode.isBlank()) {
            return VALIDATION_FAILURE;
        }
        return switch (reasonCode.trim()) {
            case "CONSENT_SCOPE_GRANTED",
                 "CONSENT_REVOKED_ATOMIC",
                 "CONSENT_SCOPE_IDEMPOTENT_REPLAY",
                 "CONSENT_REVOCATION_IDEMPOTENT_REPLAY",
                 "INPUT_VALID" -> NONE;
            case "TOKEN_UNAUTHENTICATED",
                 "TOKEN_NOT_CLIENT_BOUND",
                 "TOKEN_EXPIRED",
                 "TOKEN_CONSENT_MISMATCH" -> AUTH_FAILURE;
            case "CONSENT_NOT_FOUND",
                 "CONSENT_EXPIRED",
                 "CONSENT_REVOKED",
                 "CONSENT_NOT_AUTHORISED" -> CONSENT_STATE_FAILURE;
            case "CONSENT_SCOPE_INSUFFICIENT", "TOKEN_SCOPE_INSUFFICIENT" -> SCOPE_VIOLATION;
            case "CONSENT_VERSION_CONFLICT",
                 "CONSENT_CONCURRENCY_CONFLICT",
                 "IDEMPOTENCY_IN_PROGRESS" -> CONCURRENCY_CONFLICT;
            case "IDEMPOTENCY_PAYLOAD_CONFLICT" -> IDEMPOTENCY_CONFLICT;
            case "INVALID_SCOPE_REQUEST",
                 "INVALID_VERSION_HEADER",
                 "INVALID_DIAGNOSTIC_LIMIT",
                 "INVALID_IDEMPOTENCY_KEY",
                 "IDEMPOTENCY_KEY_REQUIRED",
                 "INVALID_CONSENT_ID",
                 "INVALID_ACCOUNT_ID",
                 "INVALID_INTERACTION_ID",
                 "INVALID_EXPECTED_VERSION",
                 "INVALID_TRACEPARENT",
                 "INVALID_OPERATION",
                 "MALFORMED_REQUEST_PAYLOAD",
                 "INVALID_QUERY_PARAMETER" -> VALIDATION_FAILURE;
            case "ACCOUNT_NOT_FOUND",
                 "IDEMPOTENCY_RECORD_NOT_FOUND" -> RESOURCE_NOT_FOUND;
            default -> SYSTEM_FAILURE;
        };
    }
}
