package com.xbank.opf.party.domain.model;

public class FxLimitExceededException extends RuntimeException {
    public FxLimitExceededException(String message) {
        super(message);
    }
}
