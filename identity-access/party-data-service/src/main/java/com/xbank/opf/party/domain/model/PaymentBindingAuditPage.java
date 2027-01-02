package com.xbank.opf.party.domain.model;

import java.util.List;
import java.util.Objects;

/**
 * Immutable bounded page of payment initiation consent binding audit records accompanied by
 * cryptographic chain verification status, rolling anchor metadata, and truncation flags (OPF-153).
 */
public record PaymentBindingAuditPage(
        String consentId,
        boolean chainVerified,
        long anchorSequence,
        String anchorPreviousHash,
        long headSequence,
        String headHash,
        int totalMatching,
        boolean truncated,
        List<PaymentConsentBindingAuditRecord> entries
) {
    public PaymentBindingAuditPage {
        Objects.requireNonNull(consentId, "consentId is required");
        Objects.requireNonNull(anchorPreviousHash, "anchorPreviousHash is required");
        Objects.requireNonNull(headHash, "headHash is required");
        entries = entries == null ? List.of() : List.copyOf(entries);
    }
}
