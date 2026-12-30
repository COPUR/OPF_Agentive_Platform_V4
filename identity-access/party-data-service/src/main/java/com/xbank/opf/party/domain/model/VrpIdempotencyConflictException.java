package com.xbank.opf.party.domain.model;

public class VrpIdempotencyConflictException extends RuntimeException {
    public VrpIdempotencyConflictException(String message) {
        super(message);
    }
}
