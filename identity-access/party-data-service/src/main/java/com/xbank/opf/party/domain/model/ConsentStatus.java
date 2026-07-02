package com.xbank.opf.party.domain.model;

public enum ConsentStatus {
    AWAITING_AUTHORISATION("AwaitingAuthorisation"),
    AUTHORISED("Authorised"),
    REVOKED("Revoked"),
    EXPIRED("Expired");

    private final String apiValue;

    ConsentStatus(String apiValue) {
        this.apiValue = apiValue;
    }

    public String apiValue() {
        return apiValue;
    }
}
