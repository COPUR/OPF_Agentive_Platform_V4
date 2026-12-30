package com.xbank.opf.party.domain.model;

public class InsuranceLimitExceededException extends RuntimeException {
    public InsuranceLimitExceededException(String message) {
        super(message);
    }
}
