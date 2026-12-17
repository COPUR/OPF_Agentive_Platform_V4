package com.xbank.opf.party.domain.model;

public class BulkStateConflictException extends RuntimeException {
    public BulkStateConflictException(String message) {
        super(message);
    }
}
