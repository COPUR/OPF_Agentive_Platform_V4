package com.xbank.opf.party.domain.model;

import java.math.BigDecimal;
import java.util.Objects;

/**
 * Target account balance threshold rule for automated VRP sweeping payments.
 */
public record VrpSweepingRule(
        String consentId,
        String targetAccountId,
        BigDecimal targetBalanceThreshold,
        String currency
) {
    public VrpSweepingRule {
        Objects.requireNonNull(consentId, "consentId is required");
        Objects.requireNonNull(targetAccountId, "targetAccountId is required");
        Objects.requireNonNull(targetBalanceThreshold, "targetBalanceThreshold is required");
        Objects.requireNonNull(currency, "currency is required");
        if (targetBalanceThreshold.compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException("targetBalanceThreshold must be > 0");
        }
    }

    public static VrpSweepingRule create(
            String consentId,
            String targetAccountId,
            BigDecimal targetBalanceThreshold,
            String currency
    ) {
        return new VrpSweepingRule(consentId, targetAccountId, targetBalanceThreshold, currency);
    }

    public BigDecimal computeSweepAmount(BigDecimal currentBalance) {
        Objects.requireNonNull(currentBalance, "currentBalance is required");
        if (currentBalance.compareTo(targetBalanceThreshold) >= 0) {
            return BigDecimal.ZERO;
        }
        return targetBalanceThreshold.subtract(currentBalance);
    }
}
