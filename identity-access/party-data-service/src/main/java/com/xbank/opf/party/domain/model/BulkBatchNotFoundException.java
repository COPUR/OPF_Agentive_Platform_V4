package com.xbank.opf.party.domain.model;

public class BulkBatchNotFoundException extends RuntimeException {
    public BulkBatchNotFoundException(String message) {
        super(message);
    }
}
