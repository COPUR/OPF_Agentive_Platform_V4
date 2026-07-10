package com.xbank.opf.acl.domain.model;

import java.time.Instant;

public record ProviderAccount(
        String accountId,
        String providerReference,
        String accountType,
        String currency,
        Instant sourceTimestamp,
        boolean silverCopy
) {
    public ProviderAccount {
        accountId = requireText(accountId, "accountId");
        providerReference = requireText(providerReference, "providerReference");
        accountType = requireText(accountType, "accountType");
        currency = requireText(currency, "currency").toUpperCase();
        sourceTimestamp = sourceTimestamp == null ? Instant.now() : sourceTimestamp;
    }

    public static ProviderAccount currentAccount(
            String accountId,
            String providerReference,
            String currency,
            Instant sourceTimestamp
    ) {
        return new ProviderAccount(accountId, providerReference, "CURRENT", currency, sourceTimestamp, false);
    }

    public ProviderAccount asSilverCopy() {
        return new ProviderAccount(accountId, providerReference, accountType, currency, sourceTimestamp, true);
    }

    public boolean isFreshEnough(Instant notOlderThan) {
        return !sourceTimestamp.isBefore(notOlderThan);
    }

    private static String requireText(String value, String fieldName) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(fieldName + " is required");
        }
        return value.trim();
    }
}
