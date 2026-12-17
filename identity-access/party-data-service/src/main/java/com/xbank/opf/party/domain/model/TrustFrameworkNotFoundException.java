package com.xbank.opf.party.domain.model;

public class TrustFrameworkNotFoundException extends RuntimeException {
    public TrustFrameworkNotFoundException(String message) {
        super(message);
    }
}
