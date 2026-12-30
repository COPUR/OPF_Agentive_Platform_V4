package com.xbank.opf.party.domain.model;

public class FxRequestNotFoundException extends RuntimeException {
    public FxRequestNotFoundException(String message) {
        super(message);
    }
}
