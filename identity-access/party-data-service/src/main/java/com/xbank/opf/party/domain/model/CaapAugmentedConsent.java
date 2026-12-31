package com.xbank.opf.party.domain.model;

import java.time.Instant;
import java.util.List;

/**
 * Augmented Open Finance consent record binding customer-selected accounts and insurance policies during CAAP approval.
 */
public record CaapAugmentedConsent(
        String consentId,
        String customerId,
        String registrationId,
        List<String> selectedAccountIds,
        List<String> selectedPolicyIds,
        CaapOperationStatus status,
        Instant augmentedAt
) {
    public CaapAugmentedConsent {
        selectedAccountIds = selectedAccountIds == null ? List.of() : List.copyOf(selectedAccountIds);
        selectedPolicyIds = selectedPolicyIds == null ? List.of() : List.copyOf(selectedPolicyIds);
    }
}
