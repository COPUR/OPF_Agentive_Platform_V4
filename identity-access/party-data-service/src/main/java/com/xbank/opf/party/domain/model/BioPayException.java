package com.xbank.opf.party.domain.model;

/**
 * Pure domain exception raised fail-closed on UAE BioPay v2.2-alpha1 draft verification or BPIP instrument-query violations.
 */
public final class BioPayException extends RuntimeException {

    public enum ErrorCategory {
        VALIDATION,
        ROLE_FORBIDDEN,
        CONFLICT,
        LIMIT_EXCEEDED,
        FEATURE_DISABLED
    }

    private final String errorCode;
    private final ErrorCategory category;

    public BioPayException(String errorCode, ErrorCategory category, String message) {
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
