package com.xbank.opf.party.domain.model;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Objects;

/**
 * Immutable SHA-256 hash-chained compliance audit entry recording every accepted, blocked,
 * or pen-test-validated Ozone Connect Base URL access evaluation (OPF-141).
 */
public record OzoneConnectAllowlistAuditRecord(
        long sequence,
        String auditId,
        OzoneConnectEnvironment environment,
        String realSourceIp,
        boolean forwardedHeaderIgnored,
        String httpMethod,
        String requestPath,
        boolean mtlsPresented,
        Outcome outcome,
        String reasonCode,
        String interactionId,
        String previousHash,
        String entryHash,
        Instant recordedAt
) {
    public static final String GENESIS_HASH = "0".repeat(64);

    public enum Outcome {
        ACCEPTED,
        BLOCKED
    }

    public OzoneConnectAllowlistAuditRecord {
        if (sequence < 1L) {
            throw new IllegalArgumentException("sequence must be >= 1");
        }
        Objects.requireNonNull(auditId, "auditId is required");
        Objects.requireNonNull(environment, "environment is required");
        Objects.requireNonNull(outcome, "outcome is required");
        Objects.requireNonNull(reasonCode, "reasonCode is required");
        Objects.requireNonNull(previousHash, "previousHash is required");
        Objects.requireNonNull(entryHash, "entryHash is required");
        Objects.requireNonNull(recordedAt, "recordedAt is required");
    }

    public static OzoneConnectAllowlistAuditRecord create(
            long sequence,
            String auditId,
            OzoneConnectEnvironment environment,
            String realSourceIp,
            boolean forwardedHeaderIgnored,
            String httpMethod,
            String requestPath,
            boolean mtlsPresented,
            Outcome outcome,
            String reasonCode,
            String interactionId,
            String previousHash,
            Instant recordedAt
    ) {
        String hash = computeHash(
                sequence, auditId, environment, realSourceIp, forwardedHeaderIgnored,
                httpMethod, requestPath, mtlsPresented, outcome, reasonCode,
                interactionId, previousHash, recordedAt
        );
        return new OzoneConnectAllowlistAuditRecord(
                sequence, auditId, environment, realSourceIp, forwardedHeaderIgnored,
                httpMethod, requestPath, mtlsPresented, outcome, reasonCode,
                interactionId, previousHash, hash, recordedAt
        );
    }

    public boolean verifyIntegrity(String expectedPreviousHash) {
        if (!Objects.equals(expectedPreviousHash, previousHash)) {
            return false;
        }
        String recomputed = computeHash(
                sequence, auditId, environment, realSourceIp, forwardedHeaderIgnored,
                httpMethod, requestPath, mtlsPresented, outcome, reasonCode,
                interactionId, previousHash, recordedAt
        );
        return Objects.equals(recomputed, entryHash);
    }

    public static String computeHash(
            long sequence,
            String auditId,
            OzoneConnectEnvironment environment,
            String realSourceIp,
            boolean forwardedHeaderIgnored,
            String httpMethod,
            String requestPath,
            boolean mtlsPresented,
            Outcome outcome,
            String reasonCode,
            String interactionId,
            String previousHash,
            Instant recordedAt
    ) {
        String canonical = sequence
                + "|" + safe(auditId)
                + "|" + environment.name()
                + "|" + safe(realSourceIp)
                + "|" + forwardedHeaderIgnored
                + "|" + safe(httpMethod)
                + "|" + safe(requestPath)
                + "|" + mtlsPresented
                + "|" + outcome.name()
                + "|" + safe(reasonCode)
                + "|" + safe(interactionId)
                + "|" + safe(previousHash)
                + "|" + recordedAt.toString();
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(canonical.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 unavailable", ex);
        }
    }

    private static String safe(String value) {
        return value == null ? "" : value.trim();
    }
}
