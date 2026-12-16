package com.xbank.opf.party.domain.model;

public class VrpLimitExceededException extends RuntimeException {
    public VrpLimitExceededException(String message) {
        super(message);
    }
}
