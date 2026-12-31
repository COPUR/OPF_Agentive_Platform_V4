package com.xbank.opf.party.domain.model;

/**
 * Pure domain exception raised fail-closed on Ozone Connect connectivity mTLS, secret-guard, or kill-switch violations.
 */
public final class OzoneConnectConnectivityException extends RuntimeException {

    public enum ErrorCategory {
        MTLS_REFUSED,
        VALIDATION,
        FEATURE_DISABLED
    }

    private final String errorCode;
    private final ErrorCategory category;

    public OzoneConnectConnectivityException(String errorCode, ErrorCategory category, String message) {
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
