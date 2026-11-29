package com.xbank.opf.acl.domain.model;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Locale;
import java.util.Objects;

public record ProviderPayment(
        String paymentId,
        String providerReference,
        String idempotencyKey,
        String sourceAccountId,
        String destinationIban,
        BigDecimal amount,
        String currency,
        String providerState,
        Instant submittedAt
) {
    public ProviderPayment {
        paymentId = requireText(paymentId, "paymentId");
        providerReference = requireText(providerReference, "providerReference");
        idempotencyKey = requireText(idempotencyKey, "idempotencyKey");
        sourceAccountId = requireText(sourceAccountId, "sourceAccountId");
        destinationIban = requireText(destinationIban, "destinationIban");
        Objects.requireNonNull(amount, "amount is required");
        if (amount.compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException("amount must be positive");
        }
        currency = requireText(currency, "currency").toUpperCase(Locale.ROOT);
        providerState = requireText(providerState, "providerState");
        submittedAt = submittedAt == null ? Instant.now() : submittedAt;
    }

    private static String requireText(String value, String fieldName) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(fieldName + " is required");
        }
        return value.trim();
    }
}
