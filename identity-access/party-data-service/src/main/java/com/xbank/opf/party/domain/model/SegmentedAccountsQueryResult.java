package com.xbank.opf.party.domain.model;

import java.time.Instant;
import java.util.List;

/**
 * Strictly segment-isolated account query result returned under a segment-bound Open Finance consent.
 */
public record SegmentedAccountsQueryResult(
        String consentId,
        String tenantId,
        LfiCustomerSegment authorisedSegment,
        List<SegmentedBankAccount> accounts,
        int hotPathQueryCount,
        Instant queriedAt
) {
    public SegmentedAccountsQueryResult {
        accounts = accounts == null ? List.of() : List.copyOf(accounts);
    }
}
