package com.xbank.opf.party.domain.model;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/**
 * Immutable command request for executing Nebras production Security Validation (penetration test)
 * tests 1 through 4 against the Ozone Connect Base URL policy (OPF-141).
 */
public record OzoneConnectSecurityValidationRequest(
        String idempotencyKey,
        String nonAllowlistedSourceIp,
        String temporarilyAllowlistedTesterIp,
        String apiHubCertSubject,
        String trustFrameworkCertSubject,
        String interactionId
) {
    public String payloadFingerprint() {
        String canonical = safe(nonAllowlistedSourceIp)
                + "|" + safe(temporarilyAllowlistedTesterIp)
                + "|" + safe(apiHubCertSubject)
                + "|" + safe(trustFrameworkCertSubject);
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
