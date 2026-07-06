package com.xbank.opf.patterns.harness.semanticcache;

import java.time.Instant;

public record SemanticCacheTelemetryEvent(
        SemanticCacheDecisionStatus status,
        String route,
        PrivacyScope privacyScope,
        String reason,
        double similarity,
        String keyHash,
        Instant occurredAt
) {
    public SemanticCacheTelemetryEvent {
        if (status == null) {
            throw new IllegalArgumentException("status is required");
        }
        route = route == null || route.isBlank() ? "model-agnostic-harness" : route;
        if (privacyScope == null) {
            privacyScope = PrivacyScope.CACHE_PROHIBITED;
        }
        if (reason == null || reason.isBlank()) {
            throw new IllegalArgumentException("reason is required");
        }
        if (similarity < 0.0 || similarity > 1.0) {
            throw new IllegalArgumentException("similarity must be between 0.0 and 1.0");
        }
        keyHash = keyHash == null ? "" : keyHash;
        if (occurredAt == null) {
            throw new IllegalArgumentException("occurredAt is required");
        }
    }
}
