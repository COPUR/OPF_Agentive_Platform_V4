package com.xbank.opf.party.domain.model;

public class TrustFrameworkLimitExceededException extends RuntimeException {
    public TrustFrameworkLimitExceededException(String message) {
        super(message);
    }
}
