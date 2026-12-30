package com.xbank.opf.party.domain.model;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Collections;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;

/**
 * Server-owned Variable Recurring Payment mandate enforcing per-payment, periodic,
 * and creditor allow-list guardrails with optimistic concurrency control.
 */
public record VrpMandate(
        String consentId,
        BigDecimal maxSinglePaymentAmount,
        BigDecimal periodicLimitAmount,
        String currency,
        Set<String> creditorAllowList,
        BigDecimal spentInPeriod,
        long version
) {
    public VrpMandate {
        if (consentId == null || consentId.isBlank()) {
            throw new IllegalArgumentException("consentId is required");
        }
        maxSinglePaymentAmount = normalizePositiveAmount(maxSinglePaymentAmount, "maxSinglePaymentAmount");
        periodicLimitAmount = normalizePositiveAmount(periodicLimitAmount, "periodicLimitAmount");
        if (periodicLimitAmount.compareTo(maxSinglePaymentAmount) < 0) {
            throw new IllegalArgumentException("periodicLimitAmount must be >= maxSinglePaymentAmount");
        }
        currency = normalizeCurrency(currency);
        if (creditorAllowList == null) {
            creditorAllowList = Set.of();
        } else {
            TreeSet<String> normalizedCreditors = creditorAllowList.stream()
                    .map(VrpMandate::normalizeCreditor)
                    .collect(Collectors.toCollection(TreeSet::new));
            creditorAllowList = Collections.unmodifiableSet(normalizedCreditors);
        }
        spentInPeriod = spentInPeriod == null
                ? BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP)
                : normalizeNonNegativeAmount(spentInPeriod, "spentInPeriod");
        if (spentInPeriod.compareTo(periodicLimitAmount) > 0) {
            throw new VrpLimitExceededException("spentInPeriod cannot exceed periodicLimitAmount");
        }
        if (version < 0) {
            throw new IllegalArgumentException("version must be >= 0");
        }
    }

    public static VrpMandate create(
            String consentId,
            BigDecimal maxSinglePaymentAmount,
            BigDecimal periodicLimitAmount,
            String currency,
            Set<String> creditorAllowList
    ) {
        return new VrpMandate(
                consentId,
                maxSinglePaymentAmount,
                periodicLimitAmount,
                currency,
                creditorAllowList,
                BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP),
                0L
        );
    }

    public boolean isCreditorAllowed(String creditorId) {
        return creditorAllowList.contains(normalizeCreditor(creditorId));
    }

    public BigDecimal remainingPeriodicLimit() {
        return periodicLimitAmount.subtract(spentInPeriod);
    }

    public void validatePaymentWithinServerCaps(BigDecimal requestedAmount, String requestedCurrency) {
        BigDecimal normalized = normalizePositiveAmount(requestedAmount, "amount");
        if (!currency.equals(normalizeCurrency(requestedCurrency))) {
            throw new IllegalArgumentException("Payment currency must match mandate currency " + currency);
        }
        if (normalized.compareTo(maxSinglePaymentAmount) > 0) {
            throw new VrpLimitExceededException(
                    "Payment amount " + normalized + " exceeds single-payment server cap " + maxSinglePaymentAmount);
        }
        BigDecimal projected = spentInPeriod.add(normalized);
        if (projected.compareTo(periodicLimitAmount) > 0) {
            throw new VrpLimitExceededException(
                    "Projected period spend " + projected + " exceeds periodic server cap " + periodicLimitAmount);
        }
    }

    public VrpMandate reserveSpend(BigDecimal delta, long expectedVersion) {
        if (this.version != expectedVersion) {
            throw new VrpStateConflictException("VRP mandate concurrent modification detected");
        }
        BigDecimal normalized = normalizePositiveAmount(delta, "amount");
        validatePaymentWithinServerCaps(normalized, currency);
        return new VrpMandate(
                consentId,
                maxSinglePaymentAmount,
                periodicLimitAmount,
                currency,
                creditorAllowList,
                spentInPeriod.add(normalized),
                version + 1L
        );
    }

    public VrpMandate releaseSpend(BigDecimal delta, long expectedVersion) {
        if (this.version != expectedVersion) {
            throw new VrpStateConflictException("VRP mandate concurrent modification detected");
        }
        BigDecimal normalized = normalizePositiveAmount(delta, "amount");
        BigDecimal updated = spentInPeriod.subtract(normalized).max(BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP));
        return new VrpMandate(
                consentId,
                maxSinglePaymentAmount,
                periodicLimitAmount,
                currency,
                creditorAllowList,
                updated,
                version + 1L
        );
    }

    public static String normalizeCreditor(String creditorId) {
        if (creditorId == null || creditorId.isBlank()) {
            throw new IllegalArgumentException("creditorId is required");
        }
        return creditorId.trim().toUpperCase(Locale.ROOT);
    }

    public static String normalizeCurrency(String rawCurrency) {
        if (rawCurrency == null || rawCurrency.isBlank()) {
            throw new IllegalArgumentException("currency is required");
        }
        String normalized = rawCurrency.trim().toUpperCase(Locale.ROOT);
        if (!normalized.matches("^[A-Z]{3}$")) {
            throw new IllegalArgumentException("currency must be an ISO 4217 3-letter code");
        }
        return normalized;
    }

    public static BigDecimal normalizePositiveAmount(BigDecimal value, String field) {
        Objects.requireNonNull(value, field + " is required");
        BigDecimal scaled = value.setScale(2, RoundingMode.HALF_UP);
        if (scaled.compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException(field + " must be positive");
        }
        return scaled;
    }

    private static BigDecimal normalizeNonNegativeAmount(BigDecimal value, String field) {
        Objects.requireNonNull(value, field + " is required");
        BigDecimal scaled = value.setScale(2, RoundingMode.HALF_UP);
        if (scaled.compareTo(BigDecimal.ZERO) < 0) {
            throw new IllegalArgumentException(field + " must be non-negative");
        }
        return scaled;
    }
}
