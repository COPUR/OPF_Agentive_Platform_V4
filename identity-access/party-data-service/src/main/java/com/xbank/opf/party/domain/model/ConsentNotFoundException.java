package com.xbank.opf.party.domain.model;

public class ConsentNotFoundException extends RuntimeException {
    public ConsentNotFoundException(String consentId) {
        super("Consent not found: " + consentId);
    }
}
