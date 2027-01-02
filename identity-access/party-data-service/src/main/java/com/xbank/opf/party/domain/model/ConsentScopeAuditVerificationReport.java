package com.xbank.opf.party.domain.model;

import java.time.Instant;
import java.util.Objects;

/**
 * Immutable cryptographic verification report for the Open Finance consent scope audit chain,
 * summarizing anchor/head hashes, per-consent outcome counts, and the exact first broken sequence
 * if tampering is detected (OPF-152).
 */
public record ConsentScopeAuditVerificationReport(
        String consentId,
        boolean chainVerified,
        long totalEntriesVerified,
        long consentEntryCount,
        long grantedCount,
        long deniedCount,
        long anchorSequence,
        String anchorPreviousHash,
        long headSequence,
        String headHash,
        Long firstBrokenSequence,
        String failureDetail,
        Instant verifiedAt
) {
    public ConsentScopeAuditVerificationReport {
        Objects.requireNonNull(anchorPreviousHash, "anchorPreviousHash is required");
        Objects.requireNonNull(headHash, "headHash is required");
        Objects.requireNonNull(verifiedAt, "verifiedAt is required");
        failureDetail = failureDetail == null ? "" : failureDetail;
    }
}
