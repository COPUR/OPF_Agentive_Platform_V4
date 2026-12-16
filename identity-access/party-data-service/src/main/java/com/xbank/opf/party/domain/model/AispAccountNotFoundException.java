package com.xbank.opf.party.domain.model;

public class AispAccountNotFoundException extends RuntimeException {
    public AispAccountNotFoundException(String accountId) {
        super("AISP account not found: " + accountId);
    }
}
