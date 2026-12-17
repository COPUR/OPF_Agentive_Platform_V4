package com.xbank.opf.party.domain.model;

import java.time.Instant;

public record InsurancePolicySummary(
        String policyId,
        String consentId,
        String holderId,
        String lfiId,
        InsuranceSector sector,
        String policyNumber,
        String status,
        String premiumDataJwe,
        Instant expiresAt
) {
}
