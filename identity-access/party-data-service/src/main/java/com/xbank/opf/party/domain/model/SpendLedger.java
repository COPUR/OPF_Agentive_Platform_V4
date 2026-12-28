package com.xbank.opf.party.domain.model;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;

/**
 * Rolling calendar period VRP spend ledger with optimistic-lock version tracking.
 */
public record SpendLedger(
        String consentId,
        String periodKey,
        BigDecimal periodicLimitAmount,
        BigDecimal cumulativeSpentAmount,
        String currency,
        long version,
        Instant updatedAt
) {
    public SpendLedger {
        Objects.requireNonNull(consentId, "consentId is required");
        Objects.requireNonNull(periodKey, "periodKey is required");
        Objects.requireNonNull(periodicLimitAmount, "periodicLimitAmount is required");
        Objects.requireNonNull(cumulativeSpentAmount, "cumulativeSpentAmount is required");
        Objects.requireNonNull(currency, "currency is required");
        Objects.requireNonNull(updatedAt, "updatedAt is required");
    }

    public static SpendLedger initialize(
            String consentId,
            String periodKey,
            BigDecimal periodicLimitAmount,
            String currency,
            Instant now
    ) {
        return new SpendLedger(consentId, periodKey, periodicLimitAmount, BigDecimal.ZERO, currency, 0L, now);
    }

    public BigDecimal remainingBalance() {
        return periodicLimitAmount.subtract(cumulativeSpentAmount);
    }

    public SpendLedger recordSpend(
            BigDecimal amount,
            String targetPeriodKey,
            long expectedVersion,
            Instant now
    ) {
        if (this.version != expectedVersion) {
            throw new VrpStateConflictException("Concurrent SpendLedger version conflict for consent: " + consentId);
        }
        BigDecimal baseSpent = this.periodKey.equals(targetPeriodKey) ? this.cumulativeSpentAmount : BigDecimal.ZERO;
        BigDecimal nextSpent = baseSpent.add(amount);
        if (nextSpent.compareTo(this.periodicLimitAmount) > 0) {
            throw new VrpLimitExceededException(
                    "VRP cumulative periodic cap exceeded for period " + targetPeriodKey
                            + ": " + nextSpent + " > " + this.periodicLimitAmount + " " + this.currency);
        }
        return new SpendLedger(
                this.consentId,
                targetPeriodKey,
                this.periodicLimitAmount,
                nextSpent,
                this.currency,
                this.version + 1L,
                now
        );
    }
}
