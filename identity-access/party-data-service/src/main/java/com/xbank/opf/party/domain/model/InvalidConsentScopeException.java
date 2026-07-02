package com.xbank.opf.party.domain.model;

public class InvalidConsentScopeException extends RuntimeException {
    public InvalidConsentScopeException(String message) {
        super(message);
    }
}
