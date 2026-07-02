package com.xbank.opf.party.domain.model;

public enum TppReviewerDecision {
    NOT_REQUIRED,
    APPROVED,
    REJECTED,
    REQUEST_CHANGES;

    public static TppReviewerDecision parse(String value) {
        if (value == null || value.isBlank()) {
            return NOT_REQUIRED;
        }
        String normalized = value.trim().toUpperCase().replace('-', '_').replace(' ', '_');
        for (TppReviewerDecision decision : values()) {
            if (decision.name().equals(normalized)) {
                return decision;
            }
        }
        throw new TppAdmissionException("Unsupported reviewer decision: " + value);
    }

    public boolean requiresReviewer() {
        return this == APPROVED || this == REJECTED || this == REQUEST_CHANGES;
    }
}
