package com.xbank.opf.party.domain.model;

public class BulkLimitExceededException extends RuntimeException {
    public BulkLimitExceededException(String message) {
        super(message);
    }
}
