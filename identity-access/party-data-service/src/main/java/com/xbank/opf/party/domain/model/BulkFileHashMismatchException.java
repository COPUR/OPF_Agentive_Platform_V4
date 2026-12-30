package com.xbank.opf.party.domain.model;

public class BulkFileHashMismatchException extends RuntimeException {
    public BulkFileHashMismatchException(String message) {
        super(message);
    }
}
