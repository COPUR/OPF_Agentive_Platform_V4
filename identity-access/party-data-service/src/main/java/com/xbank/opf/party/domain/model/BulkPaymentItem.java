package com.xbank.opf.party.domain.model;

import java.math.BigDecimal;
import java.util.Locale;
import java.util.Objects;

public record BulkPaymentItem(
        String itemId,
        String creditorName,
        String creditorIban,
        BigDecimal amount,
        String currency,
        CopMatchResult copResult,
        BulkItemReconciliationStatus reconciliationStatus
) {
    public BulkPaymentItem {
        itemId = requireNonBlank(itemId, "itemId");
        creditorName = requireNonBlank(creditorName, "creditorName");
        creditorIban = requireNonBlank(creditorIban, "creditorIban").replaceAll("\\s+", "").toUpperCase(Locale.ROOT);
        if (amount == null) {
            throw new IllegalArgumentException("amount is required");
        }
        if (amount.signum() <= 0) {
            throw new IllegalArgumentException("amount must be positive");
        }
        currency = requireNonBlank(currency, "currency").toUpperCase(Locale.ROOT);
        if (currency.length() != 3) {
            throw new IllegalArgumentException("currency must be an ISO 4217 3-letter code");
        }
        reconciliationStatus = reconciliationStatus == null
                ? BulkItemReconciliationStatus.PENDING
                : reconciliationStatus;
    }

    public static BulkPaymentItem of(
            String itemId,
            String creditorName,
            String creditorIban,
            BigDecimal amount,
            String currency
    ) {
        return new BulkPaymentItem(
                itemId,
                creditorName,
                creditorIban,
                amount,
                currency,
                null,
                BulkItemReconciliationStatus.PENDING
        );
    }

    public BulkPaymentItem withCopAssessment(CopMatchResult result) {
        Objects.requireNonNull(result, "copResult is required");
        BulkItemReconciliationStatus nextStatus = switch (result) {
            case MATCH -> BulkItemReconciliationStatus.COP_MATCHED;
            case CLOSE_MATCH -> BulkItemReconciliationStatus.COP_CLOSE_MATCH_REVIEW;
            case NO_MATCH -> BulkItemReconciliationStatus.REJECTED_NO_MATCH;
        };
        return new BulkPaymentItem(itemId, creditorName, creditorIban, amount, currency, result, nextStatus);
    }

    public BulkPaymentItem markSettled() {
        return new BulkPaymentItem(
                itemId,
                creditorName,
                creditorIban,
                amount,
                currency,
                copResult,
                BulkItemReconciliationStatus.SETTLED
        );
    }

    private static String requireNonBlank(String value, String field) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(field + " is required");
        }
        return value.trim();
    }
}
