package com.xbank.opf.party.domain.model;

public class FxFeatureDisabledException extends RuntimeException {
    public FxFeatureDisabledException(String message) {
        super(message);
    }
}
