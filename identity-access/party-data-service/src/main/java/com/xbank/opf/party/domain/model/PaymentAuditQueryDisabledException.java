package com.xbank.opf.party.domain.model;

/**
 * Fail-closed domain exception raised when the payment consent binding audit query kill switch
 * ({@code opf.payment-binding-audit.query-enabled=false}) is disabled while audit writes continue (OPF-153).
 */
public class PaymentAuditQueryDisabledException extends RuntimeException {

    private static final String REASON_CODE = "PAYMENT_AUDIT_QUERY_DISABLED";
    private final String traceparent;

    public PaymentAuditQueryDisabledException(String message) {
        this(message, null);
    }

    public PaymentAuditQueryDisabledException(String message, String traceparent) {
        super(message);
        this.traceparent = traceparent;
    }

    public String reasonCode() {
        return REASON_CODE;
    }

    public String traceparent() {
        return traceparent;
    }
}
