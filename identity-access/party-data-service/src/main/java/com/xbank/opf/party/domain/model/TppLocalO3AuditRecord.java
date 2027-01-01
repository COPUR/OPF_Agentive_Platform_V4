package com.xbank.opf.party.domain.model;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;

/**
 * Append-only SHA-256 hash-chained audit record for OPF TPP sandbox local O3 operations (OPF-142).
 * Never stores raw private keys, cleartext PII, or bearer tokens.
 */
public record TppLocalO3AuditRecord(
        long sequence,
        String auditId,
        String clientId,
        String action,
        Outcome outcome,
        String reasonCode,
        int hostedO3CallsCount,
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

    public static TppLocalO3AuditRecord create(
            long sequence,
            String auditId,
            String clientId,
            String action,
            Outcome outcome,
            String reasonCode,
            int hostedO3CallsCount,
            String actorRole,
            String interactionId,
            String previousHash,
            Instant recordedAt
    ) {
        String prev = (previousHash == null || previousHash.isBlank()) ? GENESIS_HASH : previousHash;
        String hash = computeEntryHash(
                sequence, auditId, clientId, action, outcome, reasonCode,
                hostedO3CallsCount, actorRole, interactionId, prev, recordedAt
        );
        return new TppLocalO3AuditRecord(
                sequence, auditId, clientId, action, outcome, reasonCode,
                hostedO3CallsCount, actorRole, interactionId, prev, hash, recordedAt
        );
    }

    public static boolean verifyChain(List<TppLocalO3AuditRecord> records) {
        if (records == null) {
            return false;
        }
        String expectedPrev = GENESIS_HASH;
        long expectedSeq = 1L;
        for (TppLocalO3AuditRecord r : records) {
            if (r == null || r.sequence() != expectedSeq) {
                return false;
            }
            if (!Objects.equals(expectedPrev, r.previousHash())) {
                return false;
            }
            String recomputed = computeEntryHash(
                    r.sequence(), r.auditId(), r.clientId(), r.action(), r.outcome(), r.reasonCode(),
                    r.hostedO3CallsCount(), r.actorRole(), r.interactionId(), r.previousHash(), r.recordedAt()
            );
            if (!Objects.equals(recomputed, r.entryHash())) {
                return false;
            }
            expectedPrev = r.entryHash();
            expectedSeq++;
        }
        return true;
    }

    public static String computeEntryHash(
            long sequence,
            String auditId,
            String clientId,
            String action,
            Outcome outcome,
            String reasonCode,
            int hostedO3CallsCount,
            String actorRole,
            String interactionId,
            String previousHash,
            Instant recordedAt
    ) {
        String canonical = sequence + "|"
                + safe(auditId) + "|"
                + safe(clientId) + "|"
                + safe(action) + "|"
                + (outcome == null ? "" : outcome.name()) + "|"
                + safe(reasonCode) + "|"
                + hostedO3CallsCount + "|"
                + safe(actorRole) + "|"
                + safe(interactionId) + "|"
                + safe(previousHash) + "|"
                + (recordedAt == null ? "" : recordedAt.toString());
        return sha256Hex(canonical);
    }

    public static String sha256Hex(String payload) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest((payload == null ? "" : payload).getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 unavailable", ex);
        }
    }

    private static String safe(String value) {
        return value == null ? "" : value;
    }
}
