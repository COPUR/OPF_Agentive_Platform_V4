package com.xbank.opf.mediator.domain.model;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Locale;
import java.util.Objects;

public record PaymentCommand(
        String commandId,
        String idempotencyKey,
        String sourceAccount,
        String targetAccount,
        BigDecimal amount,
        String currency,
        String traceId,
        long epoch,
        PaymentCommandStatus status,
        Instant createdAt,
        Instant updatedAt
) {
    public PaymentCommand {
        commandId = requireText(commandId, "commandId");
        idempotencyKey = requireText(idempotencyKey, "idempotencyKey");
        sourceAccount = requireText(sourceAccount, "sourceAccount");
        targetAccount = requireText(targetAccount, "targetAccount");
        Objects.requireNonNull(amount, "amount is required");
        if (amount.compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException("amount must be positive");
        }
        currency = requireText(currency, "currency").toUpperCase(Locale.ROOT);
        if (currency.length() != 3) {
            throw new IllegalArgumentException("currency must be a 3-letter ISO-4217 code");
        }
        traceId = requireText(traceId, "traceId");
        if (epoch < 0) {
            throw new IllegalArgumentException("epoch cannot be negative");
        }
        Objects.requireNonNull(status, "status is required");
        Objects.requireNonNull(createdAt, "createdAt is required");
        updatedAt = updatedAt == null ? createdAt : updatedAt;
    }

    public static PaymentCommand create(
            String commandId,
            String idempotencyKey,
            String sourceAccount,
            String targetAccount,
            BigDecimal amount,
            String currency,
            String traceId,
            long epoch,
            Instant now
    ) {
        return new PaymentCommand(
                commandId,
                idempotencyKey,
                sourceAccount,
                targetAccount,
                amount,
                currency,
                traceId,
                epoch,
                PaymentCommandStatus.RECEIVED,
                now,
                now
        );
    }

    public PaymentCommand transitionTo(PaymentCommandStatus nextStatus, Instant now) {
        Objects.requireNonNull(nextStatus, "nextStatus is required");
        Objects.requireNonNull(now, "timestamp is required");
        return new PaymentCommand(
                commandId,
                idempotencyKey,
                sourceAccount,
                targetAccount,
                amount,
                currency,
                traceId,
                epoch,
                nextStatus,
                createdAt,
                now
        );
    }

    private static String requireText(String value, String field) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(field + " is required");
        }
        return value.trim();
    }
}
