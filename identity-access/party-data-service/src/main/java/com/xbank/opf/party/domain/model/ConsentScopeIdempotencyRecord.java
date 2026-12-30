package com.xbank.opf.party.domain.model;

import java.time.Instant;
import java.util.List;
import java.util.Objects;

/**
 * Immutable client-scoped idempotency record binding an Open Finance consent scope enforcement
 * decision and canonical request payload fingerprint to its original compliance audit anchor (OPF-130).
 */
public record ConsentScopeIdempotencyRecord(
        String decisionId,
        String clientId,
        String idempotencyKey,
        String operation,
        String consentId,
        String requestedScope,
        String resourceId,
        String payloadFingerprint,
        ConsentScopeEnforcementDecision originalDecision,
        String originalAuditId,
        String originalAuditHash,
        List<AispBalance> balanceSnapshot,
        Instant recordedAt
) {
    public static final int MAX_KEY_LENGTH = 128;

    public ConsentScopeIdempotencyRecord {
        Objects.requireNonNull(decisionId, "decisionId is required");
        Objects.requireNonNull(clientId, "clientId is required");
        Objects.requireNonNull(idempotencyKey, "idempotencyKey is required");
        Objects.requireNonNull(operation, "operation is required");
        Objects.requireNonNull(consentId, "consentId is required");
        Objects.requireNonNull(requestedScope, "requestedScope is required");
        Objects.requireNonNull(payloadFingerprint, "payloadFingerprint is required");
        Objects.requireNonNull(originalDecision, "originalDecision is required");
        Objects.requireNonNull(originalAuditId, "originalAuditId is required");
        Objects.requireNonNull(originalAuditHash, "originalAuditHash is required");
        balanceSnapshot = balanceSnapshot == null ? List.of() : List.copyOf(balanceSnapshot);
        Objects.requireNonNull(recordedAt, "recordedAt is required");
    }

    public static boolean isValidIdempotencyKey(String rawKey) {
        if (rawKey == null || rawKey.isBlank()) {
            return false;
        }
        for (int i = 0; i < rawKey.length(); i++) {
            char ch = rawKey.charAt(i);
            if (ch < 0x20 || ch == 0x7F) {
                return false;
            }
        }
        return rawKey.trim().length() <= MAX_KEY_LENGTH;
    }

    public static String computePayloadFingerprint(
            String operation,
            String consentId,
            String canonicalScope,
            String resourceId,
            String clientId
    ) {
        String canonical = safe(operation) + "|" + safe(consentId) + "|" + safe(canonicalScope)
                + "|" + safe(resourceId) + "|" + safe(clientId);
        return ConsentScopeAuditEntry.digestHex(canonical, "SHA-256");
    }

    private static String safe(String value) {
        return value == null ? "" : value.trim();
    }
}
