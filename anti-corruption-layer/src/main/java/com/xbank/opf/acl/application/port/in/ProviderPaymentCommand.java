package com.xbank.opf.acl.application.port.in;

import com.xbank.opf.acl.domain.model.AclTraceContext;

import java.math.BigDecimal;
import java.util.Locale;
import java.util.Objects;

public record ProviderPaymentCommand(
        String paymentId,
        String idempotencyKey,
        String sourceAccountId,
        String destinationIban,
        BigDecimal amount,
        String currency,
        String consentId,
        String tppId,
        String interactionId,
        String traceId,
        long epoch
) {
    public ProviderPaymentCommand {
        paymentId = requireText(paymentId, "paymentId");
        idempotencyKey = requireText(idempotencyKey, "idempotencyKey");
        sourceAccountId = requireText(sourceAccountId, "sourceAccountId");
        destinationIban = requireText(destinationIban, "destinationIban");
        Objects.requireNonNull(amount, "amount is required");
        if (amount.compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException("amount must be positive");
        }
        currency = requireText(currency, "currency").toUpperCase(Locale.ROOT);
        if (currency.length() != 3) {
            throw new IllegalArgumentException("currency must be a 3-letter ISO-4217 code");
        }
        consentId = requireText(consentId, "consentId");
        tppId = requireText(tppId, "tppId");
        interactionId = requireText(interactionId, "interactionId");
        traceId = requireText(traceId, "traceId");
        if (epoch < 0) {
            throw new IllegalArgumentException("epoch cannot be negative");
        }
    }

    public AclTraceContext traceContext() {
        return new AclTraceContext(traceId, interactionId, epoch);
    }

    public String payloadFingerprint() {
        return sourceAccountId + "|" + destinationIban + "|" + amount.stripTrailingZeros().toPlainString() + "|" + currency;
    }

    private static String requireText(String value, String fieldName) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(fieldName + " is required");
        }
        return value.trim();
    }
}
