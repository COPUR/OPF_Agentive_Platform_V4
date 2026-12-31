package com.xbank.opf.party.domain.model;

import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * Result for Ozone Connect v2.1 POST /consent/action/augment carrying bound customer accounts and LFI metadata.
 */
public record ConsentActionAugmentResult(
        String consentId,
        String tppClientId,
        String customerId,
        String consentType,
        List<String> permissions,
        List<String> accountIds,
        Map<String, String> lfiMetadata,
        Instant augmentedAt
) {
    public ConsentActionAugmentResult {
        permissions = permissions == null ? List.of() : List.copyOf(permissions);
        accountIds = accountIds == null ? List.of() : List.copyOf(accountIds);
        lfiMetadata = lfiMetadata == null ? Map.of() : Map.copyOf(lfiMetadata);
    }
}
