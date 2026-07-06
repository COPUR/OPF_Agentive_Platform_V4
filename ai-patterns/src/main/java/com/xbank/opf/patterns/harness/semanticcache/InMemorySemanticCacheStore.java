package com.xbank.opf.patterns.harness.semanticcache;

import org.springframework.stereotype.Repository;

import java.util.Comparator;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

@Repository
public class InMemorySemanticCacheStore implements SemanticCacheStorePort {

    private final ConcurrentMap<String, SemanticCacheEntry> entries = new ConcurrentHashMap<>();

    @Override
    public Optional<SemanticCacheMatch> findNearest(SemanticCacheKey key, double[] embedding) {
        return entries.values().stream()
                .filter(entry -> samePrivacyPartition(entry.key(), key))
                .map(entry -> new SemanticCacheMatch(entry, cosineSimilarity(entry.embedding(), embedding)))
                .max(Comparator.comparingDouble(SemanticCacheMatch::similarity));
    }

    @Override
    public void save(SemanticCacheEntry entry) {
        entries.put(entry.key().keyHash(), entry);
    }

    private boolean samePrivacyPartition(SemanticCacheKey stored, SemanticCacheKey requested) {
        return stored.route().equals(requested.route())
                && stored.privacyScope() == requested.privacyScope()
                && stored.privacyPartition().equals(requested.privacyPartition());
    }

    private double cosineSimilarity(double[] left, double[] right) {
        int dimensions = Math.min(left.length, right.length);
        double dot = 0.0;
        double leftMagnitude = 0.0;
        double rightMagnitude = 0.0;
        for (int index = 0; index < dimensions; index++) {
            dot += left[index] * right[index];
            leftMagnitude += left[index] * left[index];
            rightMagnitude += right[index] * right[index];
        }
        if (leftMagnitude == 0.0 || rightMagnitude == 0.0) {
            return 0.0;
        }
        return Math.max(0.0, Math.min(1.0, dot / (Math.sqrt(leftMagnitude) * Math.sqrt(rightMagnitude))));
    }
}
