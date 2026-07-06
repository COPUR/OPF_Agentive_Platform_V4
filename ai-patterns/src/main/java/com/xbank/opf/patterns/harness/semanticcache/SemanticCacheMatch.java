package com.xbank.opf.patterns.harness.semanticcache;

public record SemanticCacheMatch(SemanticCacheEntry entry, double similarity) {
    public SemanticCacheMatch {
        if (entry == null) {
            throw new IllegalArgumentException("entry is required");
        }
        if (similarity < 0.0 || similarity > 1.0) {
            throw new IllegalArgumentException("similarity must be between 0.0 and 1.0");
        }
    }
}
