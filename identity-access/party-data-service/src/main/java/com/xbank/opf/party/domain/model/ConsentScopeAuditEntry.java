package com.xbank.opf.party.domain.model;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Objects;

/**
 * Immutable SHA-256 hash-chained compliance audit trail entry capturing every granted or denied
 * Open Finance consent scope enforcement state transition (OPF-134).
 */
public record ConsentScopeAuditEntry(
        long sequence,
        String auditId,
        String consentId,
        String clientId,
        String interactionId,
        ConsentScopeEnforcementDecision.Outcome outcome,
        String reasonCode,
        String requestedScope,
        String grantedScope,
        String previousHash,
        String entryHash,
        Instant recordedAt
) {
    public static final String GENESIS_HASH = "0".repeat(64);

    public ConsentScopeAuditEntry {
        Objects.requireNonNull(auditId, "auditId is required");
        Objects.requireNonNull(outcome, "outcome is required");
        Objects.requireNonNull(reasonCode, "reasonCode is required");
        Objects.requireNonNull(previousHash, "previousHash is required");
        Objects.requireNonNull(entryHash, "entryHash is required");
        Objects.requireNonNull(recordedAt, "recordedAt is required");
    }

    public static ConsentScopeAuditEntry create(
            long sequence,
            String auditId,
            String consentId,
            String clientId,
            String interactionId,
            ConsentScopeEnforcementDecision.Outcome outcome,
            String reasonCode,
            String requestedScope,
            String grantedScope,
            String previousHash,
            Instant recordedAt
    ) {
        String hash = computeHash(
                sequence, auditId, consentId, clientId, interactionId,
                outcome, reasonCode, requestedScope, grantedScope, previousHash, recordedAt
        );
        return new ConsentScopeAuditEntry(
                sequence, auditId, consentId, clientId, interactionId,
                outcome, reasonCode, requestedScope, grantedScope, previousHash, hash, recordedAt
        );
    }

    public boolean verifyIntegrity(String expectedPreviousHash) {
        if (!Objects.equals(expectedPreviousHash, previousHash)) {
            return false;
        }
        String recomputed = computeHash(
                sequence, auditId, consentId, clientId, interactionId,
                outcome, reasonCode, requestedScope, grantedScope, previousHash, recordedAt
        );
        return Objects.equals(recomputed, entryHash);
    }

    public static String computeHash(
            long sequence,
            String auditId,
            String consentId,
            String clientId,
            String interactionId,
            ConsentScopeEnforcementDecision.Outcome outcome,
            String reasonCode,
            String requestedScope,
            String grantedScope,
            String previousHash,
            Instant recordedAt
    ) {
        String canonical = sequence + "|" + safe(auditId) + "|" + safe(consentId) + "|" + safe(clientId)
                + "|" + safe(interactionId) + "|" + outcome.name() + "|" + safe(reasonCode)
                + "|" + safe(requestedScope) + "|" + safe(grantedScope) + "|" + safe(previousHash)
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
