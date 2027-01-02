package com.xbank.opf.party.domain.model;

/**
 * Domain exception raised when a client-scoped payment initiation idempotency record is absent,
 * expired, or owned by a different client or consent (OPF-151).
 */
public class PaymentIdempotencyRecordNotFoundException extends RuntimeException {

    private static final String REASON_CODE = "IDEMPOTENCY_RECORD_NOT_FOUND";
    private final String traceparent;

    public PaymentIdempotencyRecordNotFoundException(String message) {
        this(message, null);
    }

    public PaymentIdempotencyRecordNotFoundException(String message, String traceparent) {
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
