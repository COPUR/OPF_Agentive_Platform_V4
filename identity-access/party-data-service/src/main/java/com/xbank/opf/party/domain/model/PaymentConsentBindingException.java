package com.xbank.opf.party.domain.model;

/**
 * Fail-closed domain exception raised when payment initiation consent binding, idempotency verification,
 * or single-use replay protection fails, carrying tamper-evident audit chain evidence (OPF-131 / OPF-136).
 */
public class PaymentConsentBindingException extends RuntimeException {

    private final String reasonCode;
    private final String auditId;
    private final String entryHash;
    private final boolean conflict;

    public PaymentConsentBindingException(
            String reasonCode,
            String message,
            String auditId,
            String entryHash,
            boolean conflict
    ) {
        super(message);
        this.reasonCode = reasonCode;
        this.auditId = auditId;
        this.entryHash = entryHash;
        this.conflict = conflict;
    }

    public String reasonCode() {
        return reasonCode;
    }

    public String auditId() {
        return auditId;
    }

    public String entryHash() {
        return entryHash;
    }

    public boolean isConflict() {
        return conflict;
    }
}
