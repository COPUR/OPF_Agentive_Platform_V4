package com.xbank.opf.party.domain.model;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;

/**
 * Immutable idempotent receipt atomically bound to a single-use Open Finance payment consent,
 * carrying tamper-evident hash-chained audit metadata (OPF-131 / OPF-136).
 */
public record PaymentInitiationReceipt(
        String paymentId,
        String consentId,
        String idempotencyKey,
        String clientId,
        String payloadFingerprint,
        String creditorAccount,
        BigDecimal amount,
        String currency,
        String status,
        boolean idempotentReplay,
        String auditId,
        long auditSequence,
        String auditHash,
        Instant initiatedAt
) {
    public PaymentInitiationReceipt {
        Objects.requireNonNull(paymentId, "paymentId is required");
        Objects.requireNonNull(consentId, "consentId is required");
        Objects.requireNonNull(idempotencyKey, "idempotencyKey is required");
        Objects.requireNonNull(clientId, "clientId is required");
        Objects.requireNonNull(payloadFingerprint, "payloadFingerprint is required");
        Objects.requireNonNull(creditorAccount, "creditorAccount is required");
        Objects.requireNonNull(amount, "amount is required");
        Objects.requireNonNull(currency, "currency is required");
        Objects.requireNonNull(status, "status is required");
        Objects.requireNonNull(auditId, "auditId is required");
        Objects.requireNonNull(auditHash, "auditHash is required");
        Objects.requireNonNull(initiatedAt, "initiatedAt is required");
    }

    public PaymentInitiationReceipt withAuditEvidence(String newAuditId, long newAuditSequence, String newAuditHash) {
        return new PaymentInitiationReceipt(
                paymentId,
                consentId,
                idempotencyKey,
                clientId,
                payloadFingerprint,
                creditorAccount,
                amount,
                currency,
                status,
                false,
                newAuditId,
                newAuditSequence,
                newAuditHash,
                initiatedAt
        );
    }

    public PaymentInitiationReceipt asIdempotentReplay(String replayAuditId, long replayAuditSequence, String replayAuditHash) {
        return new PaymentInitiationReceipt(
                paymentId,
                consentId,
                idempotencyKey,
                clientId,
                payloadFingerprint,
                creditorAccount,
                amount,
                currency,
                status,
                true,
                replayAuditId,
                replayAuditSequence,
                replayAuditHash,
                initiatedAt
        );
    }
}
