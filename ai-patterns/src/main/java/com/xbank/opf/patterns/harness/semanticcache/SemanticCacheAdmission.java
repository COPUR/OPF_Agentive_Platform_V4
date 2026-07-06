package com.xbank.opf.patterns.harness.semanticcache;

import java.time.Duration;

public record SemanticCacheAdmission(
        boolean cacheable,
        SemanticCacheKey key,
        PrivacyScope privacyScope,
        Duration ttl,
        double minimumSimilarity,
        String reason
) {
    public SemanticCacheAdmission {
        if (privacyScope == null) {
            throw new IllegalArgumentException("privacyScope is required");
        }
        if (cacheable && key == null) {
            throw new IllegalArgumentException("key is required when admission is cacheable");
        }
        if (ttl == null) {
            throw new IllegalArgumentException("ttl is required");
        }
        if (minimumSimilarity < 0.0 || minimumSimilarity > 1.0) {
            throw new IllegalArgumentException("minimumSimilarity must be between 0.0 and 1.0");
        }
        if (reason == null || reason.isBlank()) {
            throw new IllegalArgumentException("reason is required");
        }
    }

    public static SemanticCacheAdmission admitted(SemanticCacheKey key, Duration ttl, double minimumSimilarity, String reason) {
        return new SemanticCacheAdmission(true, key, key.privacyScope(), ttl, minimumSimilarity, reason);
    }

    public static SemanticCacheAdmission bypassed(PrivacyScope privacyScope, String reason) {
        return new SemanticCacheAdmission(false, null, privacyScope, Duration.ZERO, 1.0, reason);
    }
}
