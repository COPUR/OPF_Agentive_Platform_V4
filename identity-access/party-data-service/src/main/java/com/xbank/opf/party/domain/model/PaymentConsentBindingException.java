package com.xbank.opf.party.domain.model;

/**
 * Fail-closed domain exception raised when payment initiation consent binding, idempotency verification,
 * or single-use replay protection fails (OPF-131).
 */
public class PaymentConsentBindingException extends RuntimeException {

    private final String reasonCode;
    private final String auditId;
    private final boolean conflict;
    private final boolean badRequest;

    public PaymentConsentBindingException(String reasonCode, String message, String auditId, boolean conflict) {
        this(reasonCode, message, auditId, conflict, false);
    }

    public PaymentConsentBindingException(
            String reasonCode,
            String message,
            String auditId,
            boolean conflict,
            boolean badRequest
    ) {
        super(message);
        this.reasonCode = reasonCode;
        this.auditId = auditId;
        this.conflict = conflict;
        this.badRequest = badRequest;
    }

    public String reasonCode() {
        return reasonCode;
    }

    public String auditId() {
        return auditId;
    }

    public boolean isConflict() {
        return conflict;
    }

    public boolean isBadRequest() {
        return badRequest;
    }
}
