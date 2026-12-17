package com.xbank.opf.party.domain.model;

public class TrustFrameworkFeatureDisabledException extends RuntimeException {
    public TrustFrameworkFeatureDisabledException(String message) {
        super(message);
    }
}
