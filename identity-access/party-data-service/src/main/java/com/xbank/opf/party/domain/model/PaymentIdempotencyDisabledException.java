package com.xbank.opf.party.domain.model;

/**
 * Fail-closed domain exception raised when the payment initiation idempotency kill switch
 * ({@code opf.payment-binding-idempotency.enabled=false}) is disabled (OPF-151).
 */
public class PaymentIdempotencyDisabledException extends RuntimeException {

    private static final String REASON_CODE = "PAYMENT_IDEMPOTENCY_DISABLED";
    private final String traceparent;

    public PaymentIdempotencyDisabledException(String message) {
        this(message, null);
    }

    public PaymentIdempotencyDisabledException(String message, String traceparent) {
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
