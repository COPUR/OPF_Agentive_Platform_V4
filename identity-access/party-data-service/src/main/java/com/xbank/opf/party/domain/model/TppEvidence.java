package com.xbank.opf.party.domain.model;

import java.time.Instant;

public record TppEvidence(String evidenceType, String reference, Instant capturedAt) {
    public TppEvidence {
        if (evidenceType == null || evidenceType.isBlank()) {
            throw new TppAdmissionException("Evidence type is required");
        }
        if (reference == null || reference.isBlank()) {
            throw new TppAdmissionException("Evidence reference is required");
        }
        if (capturedAt == null) {
            throw new TppAdmissionException("Evidence capture time is required");
        }
        evidenceType = evidenceType.trim();
        reference = reference.trim();
    }
}
