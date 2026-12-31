package com.xbank.opf.party.domain.model;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Objects;

/**
 * Tamper-evident SHA-256 hash-chained audit entry for Project Aperta roadmap design-note
 * and specification-gate evaluations (OPF-77).
 */
public record ApertaRoadmapAuditRecord(
        long sequence,
        String auditId,
        String cardId,
        String action,
        Outcome outcome,
        String reasonCode,
        String actorRole,
        String interactionId,
        String previousHash,
        String entryHash,
        Instant recordedAt
) {

    public static final String GENESIS_HASH =
            "0000000000000000000000000000000000000000000000000000000000000000";

    public enum Outcome {
        ACCEPTED,
        BLOCKED
    }

    public ApertaRoadmapAuditRecord {
        Objects.requireNonNull(auditId, "auditId must not be null");
        Objects.requireNonNull(cardId, "cardId must not be null");
        Objects.requireNonNull(action, "action must not be null");
        Objects.requireNonNull(outcome, "outcome must not be null");
        Objects.requireNonNull(reasonCode, "reasonCode must not be null");
        Objects.requireNonNull(previousHash, "previousHash must not be null");
        Objects.requireNonNull(entryHash, "entryHash must not be null");
        Objects.requireNonNull(recordedAt, "recordedAt must not be null");
    }

    public static String computeHash(
            long sequence,
            String auditId,
            String cardId,
            String action,
            Outcome outcome,
            String reasonCode,
            String actorRole,
            String interactionId,
            String previousHash,
            Instant recordedAt
    ) {
        String canonical = sequence + "|"
                + safe(auditId) + "|"
                + safe(cardId) + "|"
                + safe(action) + "|"
                + outcome.name() + "|"
                + safe(reasonCode) + "|"
                + safe(actorRole) + "|"
                + safe(interactionId) + "|"
                + safe(previousHash) + "|"
                + recordedAt.toString();
        return sha256Hex(canonical);
    }

    public boolean verifyLink(String expectedPreviousHash) {
        if (!previousHash.equals(expectedPreviousHash)) {
            return false;
        }
        String recomputed = computeHash(
                sequence,
                auditId,
                cardId,
                action,
                outcome,
                reasonCode,
                actorRole,
                interactionId,
                previousHash,
                recordedAt
        );
        return entryHash.equals(recomputed);
    }

    public static String sha256Hex(String input) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(input.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 MessageDigest unavailable", ex);
        }
    }

    private static String safe(String value) {
        return value == null ? "" : value;
    }
}
