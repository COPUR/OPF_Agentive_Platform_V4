package com.xbank.opf.party.domain.model;

import java.util.List;
import java.util.Objects;

/**
 * Immutable bounded page of consent scope audit entries accompanied by cryptographic chain
 * verification status, rolling anchor metadata, and truncation indicators (OPF-152).
 */
public record ConsentScopeAuditPage(
        String consentId,
        boolean chainVerified,
        long anchorSequence,
        String anchorPreviousHash,
        long headSequence,
        String headHash,
        int totalMatching,
        boolean truncated,
        List<ConsentScopeAuditEntry> entries
) {
    public ConsentScopeAuditPage {
        Objects.requireNonNull(consentId, "consentId is required");
        Objects.requireNonNull(anchorPreviousHash, "anchorPreviousHash is required");
        Objects.requireNonNull(headHash, "headHash is required");
        entries = entries == null ? List.of() : List.copyOf(entries);
    }
}
