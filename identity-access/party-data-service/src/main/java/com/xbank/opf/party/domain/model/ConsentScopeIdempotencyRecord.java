package com.xbank.opf.party.domain.model;

import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Immutable client-scoped idempotency ledger record capturing a committed Open Finance consent
 * scope enforcement, balance retrieval, or atomic revocation decision with canonical SHA-256
 * payload fingerprinting and bounded TTL expiry (OPF-149).
 */
public record ConsentScopeIdempotencyRecord(
        String clientId,
        String idempotencyKey,
        String operation,
        String consentId,
        String requestedScope,
        String grantedScope,
        String accountId,
        Long expectedVersion,
        String payloadFingerprint,
        ConsentScopeEnforcementDecision.Outcome outcome,
        String reasonCode,
        ConsentStatus resultingStatus,
        long consentVersion,
        String originalAuditId,
        String originalAuditHash,
        List<AispBalance> cachedBalances,
        long replayCount,
        Instant createdAt,
        Instant expiresAt,
        Instant lastReplayedAt
) {
    private static final Pattern SAFE_KEY_PATTERN = Pattern.compile("^[A-Za-z0-9._:-]{1,128}$");

    public ConsentScopeIdempotencyRecord {
        Objects.requireNonNull(clientId, "clientId is required");
        Objects.requireNonNull(idempotencyKey, "idempotencyKey is required");
        Objects.requireNonNull(operation, "operation is required");
        Objects.requireNonNull(consentId, "consentId is required");
        Objects.requireNonNull(payloadFingerprint, "payloadFingerprint is required");
        Objects.requireNonNull(outcome, "outcome is required");
        Objects.requireNonNull(reasonCode, "reasonCode is required");
        Objects.requireNonNull(originalAuditId, "originalAuditId is required");
        Objects.requireNonNull(originalAuditHash, "originalAuditHash is required");
        Objects.requireNonNull(createdAt, "createdAt is required");
        Objects.requireNonNull(expiresAt, "expiresAt is required");
        if (!isValidKey(idempotencyKey)) {
            throw new IllegalArgumentException(
                    "idempotencyKey must be 1..128 safe ASCII characters [A-Za-z0-9._:-]");
        }
        if (replayCount < 0L) {
            throw new IllegalArgumentException("replayCount must be >= 0");
        }
        if (!expiresAt.isAfter(createdAt)) {
            throw new IllegalArgumentException("expiresAt must be strictly after createdAt");
        }
        cachedBalances = cachedBalances == null ? List.of() : List.copyOf(cachedBalances);
    }

    public static boolean isValidKey(String candidate) {
        return candidate != null && SAFE_KEY_PATTERN.matcher(candidate).matches();
    }

    public static String computePayloadFingerprint(
            String operation,
            String consentId,
            String requestedScope,
            String accountId,
            Long expectedVersion
    ) {
        String normalizedOp = operation == null ? "" : operation.trim().toUpperCase(Locale.ROOT);
        String normalizedConsent = consentId == null ? "" : consentId.trim();
        String normalizedScopes = canonicalizeScopes(requestedScope);
        String normalizedAccount = accountId == null ? "" : accountId.trim();
        String normalizedVersion = expectedVersion == null ? "" : Long.toString(expectedVersion);
        String canonical = normalizedOp + "|" + normalizedConsent + "|" + normalizedScopes
                + "|" + normalizedAccount + "|" + normalizedVersion;
        return ConsentScopeAuditEntry.digestHex(canonical, "SHA-256");
    }

    public boolean isExpiredAt(Instant now) {
        Objects.requireNonNull(now, "now is required");
        return !now.isBefore(expiresAt);
    }

    public ConsentScopeIdempotencyRecord withReplayRecorded(Instant replayedAt) {
        Objects.requireNonNull(replayedAt, "replayedAt is required");
        return new ConsentScopeIdempotencyRecord(
                clientId,
                idempotencyKey,
                operation,
                consentId,
                requestedScope,
                grantedScope,
                accountId,
                expectedVersion,
                payloadFingerprint,
                outcome,
                reasonCode,
                resultingStatus,
                consentVersion,
                originalAuditId,
                originalAuditHash,
                cachedBalances,
                replayCount + 1L,
                createdAt,
                expiresAt,
                replayedAt
        );
    }

    private static String canonicalizeScopes(String rawScope) {
        if (rawScope == null || rawScope.isBlank()) {
            return "";
        }
        return Arrays.stream(rawScope.trim().split("\\s+"))
                .filter(token -> !token.isBlank())
                .map(token -> token.toLowerCase(Locale.ROOT))
                .distinct()
                .sorted()
                .collect(Collectors.joining(" "));
    }
}
