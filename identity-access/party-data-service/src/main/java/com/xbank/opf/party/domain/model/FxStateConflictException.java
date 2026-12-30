package com.xbank.opf.party.domain.model;

public class FxStateConflictException extends RuntimeException {
    public FxStateConflictException(String message) {
        super(message);
    }
}
