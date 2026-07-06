package com.xbank.opf.patterns.harness.semanticcache;

import java.util.Optional;

public interface SemanticCacheStorePort {
    Optional<SemanticCacheMatch> findNearest(SemanticCacheKey key, double[] embedding);

    void save(SemanticCacheEntry entry);
}
