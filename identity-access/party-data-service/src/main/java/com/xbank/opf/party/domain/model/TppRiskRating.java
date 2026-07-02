package com.xbank.opf.party.domain.model;

public enum TppRiskRating {
    LOW,
    MEDIUM,
    HIGH;

    public static TppRiskRating fromScore(double score) {
        if (score < 0.0d || score > 100.0d) {
            throw new TppAdmissionException("Risk score must be between 0 and 100");
        }
        if (score >= 75.0d) {
            return HIGH;
        }
        if (score >= 40.0d) {
            return MEDIUM;
        }
        return LOW;
    }
}
