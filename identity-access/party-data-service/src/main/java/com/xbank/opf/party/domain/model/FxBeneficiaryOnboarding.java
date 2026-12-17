package com.xbank.opf.party.domain.model;

import java.time.Instant;
import java.util.Locale;

public record FxBeneficiaryOnboarding(
        String onboardingId,
        String consentId,
        String corridor,
        String beneficiaryName,
        String beneficiaryAccount,
        String kycTier,
        String status,
        Instant createdAt
) {
    public FxBeneficiaryOnboarding {
        onboardingId = requireNonBlank(onboardingId, "onboardingId");
        consentId = requireNonBlank(consentId, "consentId");
        corridor = requireNonBlank(corridor, "corridor").toUpperCase(Locale.ROOT);
        beneficiaryName = requireNonBlank(beneficiaryName, "beneficiaryName");
        beneficiaryAccount = requireNonBlank(beneficiaryAccount, "beneficiaryAccount").replaceAll("\\s+", "").toUpperCase(Locale.ROOT);
        kycTier = requireNonBlank(kycTier, "kycTier").toUpperCase(Locale.ROOT);
        status = requireNonBlank(status, "status");
        if (createdAt == null) {
            throw new IllegalArgumentException("createdAt is required");
        }
    }

    private static String requireNonBlank(String value, String field) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(field + " is required");
        }
        return value.trim();
    }
}
