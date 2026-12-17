package com.xbank.opf.party.domain.model;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;

/**
 * OPF-31 (OF-24): Al Tareq conformance & buddy-testing execution run record across releases (R2, v2.1, v2.2).
 */
public record ConformanceRunRecord(
        String runId,
        String idempotencyKey,
        String requestFingerprint,
        String specRelease,
        String mode,
        String tppOrganisationId,
        String status,
        int contractPathsVerified,
        List<String> verifiedJourneys,
        List<String> securityProfiles,
        Instant executedAt
) {
    public ConformanceRunRecord {
        Objects.requireNonNull(runId, "runId is required");
        Objects.requireNonNull(idempotencyKey, "idempotencyKey is required");
        Objects.requireNonNull(requestFingerprint, "requestFingerprint is required");
        Objects.requireNonNull(specRelease, "specRelease is required");
        Objects.requireNonNull(mode, "mode is required");
        Objects.requireNonNull(tppOrganisationId, "tppOrganisationId is required");
        Objects.requireNonNull(status, "status is required");
        verifiedJourneys = List.copyOf(verifiedJourneys);
        securityProfiles = List.copyOf(securityProfiles);
        Objects.requireNonNull(executedAt, "executedAt is required");
    }

    public static String computeRequestFingerprint(String specRelease, String mode, String tppOrganisationId) {
        String raw = specRelease + "|" + mode + "|" + tppOrganisationId;
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(raw.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 unavailable", ex);
        }
    }
}
