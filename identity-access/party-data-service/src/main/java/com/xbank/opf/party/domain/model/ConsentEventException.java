package com.xbank.opf.party.domain.model;

/**
 * Pure domain exception raised fail-closed on Ozone Connect v2.1 consent action/event validation, state, conflict, limit, or kill-switch violations.
 */
public final class ConsentEventException extends RuntimeException {

    public enum ErrorCategory {
        VALIDATION,
        NOT_FOUND,
        CONFLICT,
        LIMIT_EXCEEDED,
        FEATURE_DISABLED
    }

    private final String errorCode;
    private final ErrorCategory category;

    public ConsentEventException(String errorCode, ErrorCategory category, String message) {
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
