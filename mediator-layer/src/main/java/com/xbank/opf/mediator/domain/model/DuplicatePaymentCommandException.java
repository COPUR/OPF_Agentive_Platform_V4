package com.xbank.opf.mediator.domain.model;

public class DuplicatePaymentCommandException extends RuntimeException {

    private final String idempotencyKey;
    private final String existingCommandId;

    public DuplicatePaymentCommandException(String idempotencyKey, String existingCommandId) {
        super("Duplicate payment command for idempotencyKey=" + idempotencyKey
                + " (existingCommandId=" + existingCommandId + ")");
        this.idempotencyKey = idempotencyKey;
        this.existingCommandId = existingCommandId;
    }

    public String getIdempotencyKey() {
        return idempotencyKey;
    }

    public String getExistingCommandId() {
        return existingCommandId;
    }
}
