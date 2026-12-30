package com.xbank.opf.party.domain.model;

import java.math.BigDecimal;
import java.time.Instant;

public record InsuranceLfiQuote(
        String quoteId,
        String lfiId,
        InsuranceSector sector,
        BigDecimal annualPremium,
        String currency,
        String coverageSummary,
        String premiumDataJwe,
        Instant validUntil
) {
}
