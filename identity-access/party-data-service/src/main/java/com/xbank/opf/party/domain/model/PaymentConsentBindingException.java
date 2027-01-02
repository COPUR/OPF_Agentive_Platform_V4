package com.xbank.opf.party.domain.model;

/**
 * Fail-closed domain exception raised when payment initiation consent binding, idempotency verification,
 * or single-use replay protection fails, carrying tamper-evident audit chain evidence, deterministic
 * failure taxonomy, and W3C traceparent correlation (OPF-131 / OPF-136 / OPF-148).
 */
public class PaymentConsentBindingException extends RuntimeException {

    private final String reasonCode;
    private final String auditId;
    private final String entryHash;
    private final boolean conflict;
    private final PaymentBindingFailureCategory failureCategory;
    private final boolean retryable;
    private final String traceparent;
    private final String traceId;

    public PaymentConsentBindingException(
            String reasonCode,
            String message,
            String auditId,
            String entryHash,
            boolean conflict
    ) {
        this(reasonCode, message, auditId, entryHash, conflict, "");
    }

    public PaymentConsentBindingException(
            String reasonCode,
            String message,
            String auditId,
            String entryHash,
            boolean conflict,
            String traceparent
    ) {
        super(message);
        this.reasonCode = reasonCode;
        this.auditId = auditId;
        this.entryHash = entryHash;
        this.conflict = conflict;
        this.failureCategory = PaymentBindingFailureCategory.classify(reasonCode);
        this.retryable = this.failureCategory.retryable();
        this.traceparent = traceparent == null ? "" : traceparent.trim();
        this.traceId = PaymentBindingTelemetryEvent.extractTraceId(this.traceparent);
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

    public PaymentBindingFailureCategory failureCategory() {
        return failureCategory;
    }

    public boolean retryable() {
        return retryable;
    }

    public String traceparent() {
        return traceparent;
    }

    public String traceId() {
        return traceId;
    }
}
