package com.xbank.opf.party.domain.model;

public class InsuranceIdempotencyConflictException extends RuntimeException {
    public InsuranceIdempotencyConflictException(String message) {
        super(message);
    }
}
