package com.xbank.opf.party.domain.model;

/**
 * Pure domain exception raised fail-closed on Ozone Connect CAAP v2.1 validation, state, expiry, conflict, limit, or kill-switch violations.
 */
public final class CaapException extends RuntimeException {

    public enum ErrorCategory {
        VALIDATION,
        NOT_FOUND,
        CONFLICT,
        LIMIT_EXCEEDED,
        FEATURE_DISABLED
    }

    private final String errorCode;
    private final ErrorCategory category;

    public CaapException(String errorCode, ErrorCategory category, String message) {
        super(message);
        this.errorCode = errorCode;
        this.category = category;
    }

    public String errorCode() {
        return errorCode;
    }

    public ErrorCategory category() {
        return category;
    }
}
