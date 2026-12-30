package com.xbank.opf.party.domain.model;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Objects;

/**
 * Immutable SHA-256 hash-chained compliance audit record capturing every granted, replayed, or denied
 * Open Finance payment initiation consent binding state transition (OPF-131 / OPF-136).
 */
public record PaymentConsentBindingAuditRecord(
        long sequence,
        String auditId,
        String consentId,
        String paymentId,
        String idempotencyKey,
        String clientId,
        String interactionId,
        Outcome outcome,
        String fromState,
        String toState,
        String reasonCode,
        String payloadFingerprint,
        String previousHash,
        String entryHash,
        Instant recordedAt
) {
    public static final String GENESIS_HASH = "0".repeat(64);

    public enum Outcome {
        GRANTED,
        IDEMPOTENT_REPLAY,
        DENIED
    }

    public PaymentConsentBindingAuditRecord {
        if (sequence < 1L) {
            throw new IllegalArgumentException("sequence must be >= 1");
        }
        Objects.requireNonNull(auditId, "auditId is required");
        Objects.requireNonNull(outcome, "outcome is required");
        Objects.requireNonNull(fromState, "fromState is required");
        Objects.requireNonNull(toState, "toState is required");
        Objects.requireNonNull(reasonCode, "reasonCode is required");
        Objects.requireNonNull(previousHash, "previousHash is required");
        Objects.requireNonNull(entryHash, "entryHash is required");
        Objects.requireNonNull(recordedAt, "recordedAt is required");
    }

    public static PaymentConsentBindingAuditRecord create(
            long sequence,
            String auditId,
            String consentId,
            String paymentId,
            String idempotencyKey,
            String clientId,
            String interactionId,
            Outcome outcome,
            String fromState,
            String toState,
            String reasonCode,
            String payloadFingerprint,
            String previousHash,
            Instant recordedAt
    ) {
        String hash = computeHash(
                sequence, auditId, consentId, paymentId, idempotencyKey, clientId, interactionId,
                outcome, fromState, toState, reasonCode, payloadFingerprint, previousHash, recordedAt
        );
        return new PaymentConsentBindingAuditRecord(
                sequence, auditId, consentId, paymentId, idempotencyKey, clientId, interactionId,
                outcome, fromState, toState, reasonCode, payloadFingerprint, previousHash, hash, recordedAt
        );
    }

    public boolean isStatePreserved() {
        return Objects.equals(fromState, toState);
    }

    public boolean verifyIntegrity(String expectedPreviousHash) {
        if (!Objects.equals(expectedPreviousHash, previousHash)) {
            return false;
        }
        String recomputed = computeHash(
                sequence, auditId, consentId, paymentId, idempotencyKey, clientId, interactionId,
                outcome, fromState, toState, reasonCode, payloadFingerprint, previousHash, recordedAt
        );
        return Objects.equals(recomputed, entryHash);
    }

    public static String computeHash(
            long sequence,
            String auditId,
            String consentId,
            String paymentId,
            String idempotencyKey,
            String clientId,
            String interactionId,
            Outcome outcome,
            String fromState,
            String toState,
            String reasonCode,
            String payloadFingerprint,
            String previousHash,
            Instant recordedAt
    ) {
        String canonical = sequence
                + "|" + safe(auditId)
                + "|" + safe(consentId)
                + "|" + safe(paymentId)
                + "|" + safe(idempotencyKey)
                + "|" + safe(clientId)
                + "|" + safe(interactionId)
                + "|" + outcome.name()
                + "|" + safe(fromState)
                + "|" + safe(toState)
                + "|" + safe(reasonCode)
                + "|" + safe(payloadFingerprint)
                + "|" + safe(previousHash)
                + "|" + recordedAt.toString();
        return digestHex(canonical, "SHA-256");
    }

    public static String digestHex(String input, String algorithm) {
        try {
            MessageDigest digest = MessageDigest.getInstance(algorithm);
            return HexFormat.of().formatHex(digest.digest(input.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("Digest algorithm unavailable: " + algorithm, ex);
        }
    }

    private static String safe(String value) {
        return value == null ? "" : value.trim();
    }
}
