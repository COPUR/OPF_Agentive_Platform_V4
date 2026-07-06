package com.xbank.opf.patterns.harness.semanticcache;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

public record SemanticCacheKey(
        String route,
        PrivacyScope privacyScope,
        String privacyPartition,
        String normalizedIntent,
        String keyHash
) {
    public SemanticCacheKey {
        if (route == null || route.isBlank()) {
            throw new IllegalArgumentException("route is required");
        }
        if (privacyScope == null) {
            throw new IllegalArgumentException("privacyScope is required");
        }
        if (privacyPartition == null || privacyPartition.isBlank()) {
            throw new IllegalArgumentException("privacyPartition is required");
        }
        if (normalizedIntent == null || normalizedIntent.isBlank()) {
            throw new IllegalArgumentException("normalizedIntent is required");
        }
        if (keyHash == null || keyHash.isBlank()) {
            throw new IllegalArgumentException("keyHash is required");
        }
    }

    public static SemanticCacheKey of(String route, PrivacyScope privacyScope, String privacyPartition, String normalizedIntent) {
        String keyMaterial = route + "|" + privacyScope + "|" + privacyPartition + "|" + normalizedIntent;
        return new SemanticCacheKey(route, privacyScope, privacyPartition, normalizedIntent, sha256(keyMaterial));
    }

    private static String sha256(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is required by the Java platform", exception);
        }
    }
}
