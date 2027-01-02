package com.xbank.opf.party.domain.model;

/**
 * Domain exception raised when a client-scoped consent scope idempotency record is absent,
 * expired, or owned by a different client or consent (OPF-149).
 */
public class ConsentIdempotencyRecordNotFoundException extends RuntimeException {

    private static final String REASON_CODE = "IDEMPOTENCY_RECORD_NOT_FOUND";

    public ConsentIdempotencyRecordNotFoundException(String message) {
        super(message);
    }

    public String reasonCode() {
        return REASON_CODE;
    }
}
