package com.xbank.opf.party.domain.model;

public class BulkIdempotencyConflictException extends RuntimeException {
    public BulkIdempotencyConflictException(String message) {
        super(message);
    }
}
