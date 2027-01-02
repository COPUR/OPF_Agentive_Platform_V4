package com.xbank.opf.party.domain.model;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * Immutable client-scoped idempotency ledger record capturing a committed Open Finance PISP
 * payment initiation consent binding with canonical SHA-256 payload fingerprint and TTL expiry (OPF-151).
 */
public record PaymentIdempotencyRecord(
        String clientId,
        String idempotencyKey,
        String consentId,
        String paymentId,
        String payloadFingerprint,
        String creditorAccount,
        BigDecimal amount,
        String currency,
        String status,
        String originalAuditId,
        String originalAuditHash,
        long replayCount,
        Instant createdAt,
        Instant expiresAt,
        Instant lastReplayedAt
) {
    private static final Pattern SAFE_KEY_PATTERN = Pattern.compile("^[A-Za-z0-9._:-]{1,128}$");

    public PaymentIdempotencyRecord {
        Objects.requireNonNull(clientId, "clientId is required");
        Objects.requireNonNull(idempotencyKey, "idempotencyKey is required");
        Objects.requireNonNull(consentId, "consentId is required");
        Objects.requireNonNull(paymentId, "paymentId is required");
        Objects.requireNonNull(payloadFingerprint, "payloadFingerprint is required");
        Objects.requireNonNull(creditorAccount, "creditorAccount is required");
        Objects.requireNonNull(amount, "amount is required");
        Objects.requireNonNull(currency, "currency is required");
        Objects.requireNonNull(status, "status is required");
        Objects.requireNonNull(originalAuditId, "originalAuditId is required");
        Objects.requireNonNull(originalAuditHash, "originalAuditHash is required");
        Objects.requireNonNull(createdAt, "createdAt is required");
        Objects.requireNonNull(expiresAt, "expiresAt is required");
        if (!isValidKey(idempotencyKey)) {
            throw new IllegalArgumentException(
                    "idempotencyKey must be 1..128 safe ASCII characters [A-Za-z0-9._:-]");
        }
        if (amount.compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException("amount must be strictly positive");
        }
        if (replayCount < 0L) {
            throw new IllegalArgumentException("replayCount must be >= 0");
        }
        if (!expiresAt.isAfter(createdAt)) {
            throw new IllegalArgumentException("expiresAt must be strictly after createdAt");
        }
    }

    public static boolean isValidKey(String candidate) {
        return candidate != null && SAFE_KEY_PATTERN.matcher(candidate).matches();
    }

    public boolean isExpiredAt(Instant now) {
        Objects.requireNonNull(now, "now is required");
        return !now.isBefore(expiresAt);
    }

    public PaymentIdempotencyRecord withReplayRecorded(Instant replayedAt) {
        Objects.requireNonNull(replayedAt, "replayedAt is required");
        return new PaymentIdempotencyRecord(
                clientId,
                idempotencyKey,
                consentId,
                paymentId,
                payloadFingerprint,
                creditorAccount,
                amount,
                currency,
                status,
                originalAuditId,
                originalAuditHash,
                replayCount + 1L,
                createdAt,
                expiresAt,
                replayedAt
        );
    }
}
