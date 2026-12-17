package com.xbank.opf.party.domain.model;

public class BulkFeatureDisabledException extends RuntimeException {
    public BulkFeatureDisabledException(String message) {
        super(message);
    }
}
