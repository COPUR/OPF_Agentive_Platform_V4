package com.xbank.opf.patterns.harness.semanticcache;

import java.time.Instant;

public record SemanticCacheEntry(
        SemanticCacheKey key,
        String role,
        String content,
        double[] embedding,
        Instant createdAt,
        Instant expiresAt,
        String traceId
) {
    public SemanticCacheEntry {
        if (key == null) {
            throw new IllegalArgumentException("key is required");
        }
        if (role == null || role.isBlank()) {
            throw new IllegalArgumentException("role is required");
        }
        if (content == null || content.isBlank()) {
            throw new IllegalArgumentException("content is required");
        }
        if (embedding == null || embedding.length == 0) {
            throw new IllegalArgumentException("embedding is required");
        }
        if (createdAt == null || expiresAt == null) {
            throw new IllegalArgumentException("createdAt and expiresAt are required");
        }
        if (!expiresAt.isAfter(createdAt)) {
            throw new IllegalArgumentException("expiresAt must be after createdAt");
        }
        traceId = traceId == null || traceId.isBlank() ? "trace-unassigned" : traceId;
        embedding = embedding.clone();
    }

    @Override
    public double[] embedding() {
        return embedding.clone();
    }
}
