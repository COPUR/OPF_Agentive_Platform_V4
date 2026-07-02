package com.xbank.opf.party.domain.model;

public enum TppAdmissionStatus {
    APPROVED("APPROVED"),
    REQUIRES_REVIEW("REQUIRES_REVIEW"),
    REJECTED("REJECTED"),
    PROVISIONED("PROVISIONED");

    private final String apiValue;

    TppAdmissionStatus(String apiValue) {
        this.apiValue = apiValue;
    }

    public String apiValue() {
        return apiValue;
    }
}
