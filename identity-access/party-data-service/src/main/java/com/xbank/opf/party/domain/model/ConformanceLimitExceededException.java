package com.xbank.opf.party.domain.model;

public class ConformanceLimitExceededException extends RuntimeException {
    public ConformanceLimitExceededException(String message) {
        super(message);
    }
}
