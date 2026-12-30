package com.xbank.opf.party.domain.model;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;

/**
 * Immutable idempotent payment initiation receipt bound atomically to a single-use payment consent.
 */
public record PaymentInitiationReceipt(
        String paymentId,
        String consentId,
        String idempotencyKey,
        String payloadFingerprint,
        String creditorAccount,
        BigDecimal amount,
        String currency,
        String status,
        String auditId,
        Instant initiatedAt
) {
    public PaymentInitiationReceipt {
        Objects.requireNonNull(paymentId, "paymentId is required");
        Objects.requireNonNull(consentId, "consentId is required");
        Objects.requireNonNull(idempotencyKey, "idempotencyKey is required");
        Objects.requireNonNull(payloadFingerprint, "payloadFingerprint is required");
        Objects.requireNonNull(creditorAccount, "creditorAccount is required");
        Objects.requireNonNull(amount, "amount is required");
        Objects.requireNonNull(currency, "currency is required");
        Objects.requireNonNull(status, "status is required");
        Objects.requireNonNull(auditId, "auditId is required");
        Objects.requireNonNull(initiatedAt, "initiatedAt is required");
    }
}
