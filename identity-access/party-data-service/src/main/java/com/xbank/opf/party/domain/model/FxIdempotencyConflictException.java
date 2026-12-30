package com.xbank.opf.party.domain.model;

public class FxIdempotencyConflictException extends RuntimeException {
    public FxIdempotencyConflictException(String message) {
        super(message);
    }
}
