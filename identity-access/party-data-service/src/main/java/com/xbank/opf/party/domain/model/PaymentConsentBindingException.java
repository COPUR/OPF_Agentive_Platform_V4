package com.xbank.opf.party.domain.model;

import java.util.Objects;

/**
 * Fail-closed domain exception thrown when payment initiation consent binding or replay validation fails (HTTP 403).
 */
public class PaymentConsentBindingException extends RuntimeException {

    private final String reasonCode;
    private final String auditId;

    public PaymentConsentBindingException(String reasonCode, String message, String auditId) {
        super(message);
        this.reasonCode = Objects.requireNonNull(reasonCode, "reasonCode is required");
        this.auditId = Objects.requireNonNull(auditId, "auditId is required");
    }

    public String reasonCode() {
        return reasonCode;
    }

    public String auditId() {
        return auditId;
    }
}
