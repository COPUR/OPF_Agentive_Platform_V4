package com.xbank.opf.party.domain.model;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;

/**
 * Immutable SHA-256 hash-chained compliance audit event for real-time AML/fraud evaluations and responses.
 */
public record AmlFraudAuditEvent(
        long sequence,
        String auditId,
        String assessmentId,
        String paymentId,
        String idempotencyKey,
        String tppId,
        String actor,
        String action,
        String fromState,
        String toState,
        int riskScore,
        List<String> triggeredIndicators,
        String deviceHashPrefix,
        String ipHashPrefix,
        String reason,
        String previousHash,
        String entryHash,
        Instant recordedAt
) {

    public static final String GENESIS_HASH = "0".repeat(64);

    public AmlFraudAuditEvent {
        if (sequence < 1L) {
            throw new IllegalArgumentException("sequence must be >= 1");
        }
        Objects.requireNonNull(auditId, "auditId");
        Objects.requireNonNull(assessmentId, "assessmentId");
        Objects.requireNonNull(paymentId, "paymentId");
        Objects.requireNonNull(previousHash, "previousHash");
        Objects.requireNonNull(entryHash, "entryHash");
        Objects.requireNonNull(recordedAt, "recordedAt");
        triggeredIndicators = triggeredIndicators == null ? List.of() : List.copyOf(triggeredIndicators);
    }

    public static AmlFraudAuditEvent create(
            long sequence,
            String auditId,
            String assessmentId,
            String paymentId,
            String idempotencyKey,
            String tppId,
            String actor,
            String action,
            String fromState,
            String toState,
            int riskScore,
            List<String> triggeredIndicators,
            String deviceHashPrefix,
            String ipHashPrefix,
            String reason,
            String previousHash,
            Instant recordedAt
    ) {
        List<String> safeIndicators = triggeredIndicators == null ? List.of() : List.copyOf(triggeredIndicators);
        String entryHash = computeHash(
                sequence, auditId, assessmentId, paymentId, idempotencyKey, tppId, actor, action,
                fromState, toState, riskScore, safeIndicators, deviceHashPrefix, ipHashPrefix, reason,
                previousHash, recordedAt
        );
        return new AmlFraudAuditEvent(
                sequence, auditId, assessmentId, paymentId, idempotencyKey, tppId, actor, action,
                fromState, toState, riskScore, safeIndicators, deviceHashPrefix, ipHashPrefix, reason,
                previousHash, entryHash, recordedAt
        );
    }

    public boolean verifyIntegrity(String expectedPreviousHash) {
        if (!Objects.equals(expectedPreviousHash, previousHash)) {
            return false;
        }
        String recomputed = computeHash(
                sequence, auditId, assessmentId, paymentId, idempotencyKey, tppId, actor, action,
                fromState, toState, riskScore, triggeredIndicators, deviceHashPrefix, ipHashPrefix,
                reason, previousHash, recordedAt
        );
        return Objects.equals(recomputed, entryHash);
    }

    public static String hashPrefix(String rawValue) {
        return sha256Hex(rawValue == null ? "" : rawValue.trim()).substring(0, 16);
    }

    public static String sha256Hex(String input) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(md.digest(input.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 unavailable", ex);
        }
    }

    private static String computeHash(
            long sequence,
            String auditId,
            String assessmentId,
            String paymentId,
            String idempotencyKey,
            String tppId,
            String actor,
            String action,
            String fromState,
            String toState,
            int riskScore,
            List<String> triggeredIndicators,
            String deviceHashPrefix,
            String ipHashPrefix,
            String reason,
            String previousHash,
            Instant recordedAt
    ) {
        String canonical = sequence
                + "|" + safe(auditId)
                + "|" + safe(assessmentId)
                + "|" + safe(paymentId)
                + "|" + safe(idempotencyKey)
                + "|" + safe(tppId)
                + "|" + safe(actor)
                + "|" + safe(action)
                + "|" + safe(fromState)
                + "|" + safe(toState)
                + "|" + riskScore
                + "|" + String.join(",", triggeredIndicators)
                + "|" + safe(deviceHashPrefix)
                + "|" + safe(ipHashPrefix)
                + "|" + safe(reason)
                + "|" + safe(previousHash)
                + "|" + recordedAt.toString();
        return sha256Hex(canonical);
    }

    private static String safe(String value) {
        return value == null ? "" : value.trim();
    }
}
