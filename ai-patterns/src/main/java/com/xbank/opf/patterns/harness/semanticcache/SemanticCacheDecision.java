package com.xbank.opf.patterns.harness.semanticcache;

import com.xbank.opf.patterns.harness.AiMessage;

import java.util.Optional;

public record SemanticCacheDecision(
        SemanticCacheDecisionStatus status,
        Optional<AiMessage> response,
        String reason,
        double similarity,
        String keyHash
) {
    public SemanticCacheDecision {
        if (status == null) {
            throw new IllegalArgumentException("status is required");
        }
        response = response == null ? Optional.empty() : response;
        if (reason == null || reason.isBlank()) {
            throw new IllegalArgumentException("reason is required");
        }
        if (similarity < 0.0 || similarity > 1.0) {
            throw new IllegalArgumentException("similarity must be between 0.0 and 1.0");
        }
        keyHash = keyHash == null ? "" : keyHash;
    }

    public boolean hit() {
        return status == SemanticCacheDecisionStatus.HIT && response.isPresent();
    }

    public static SemanticCacheDecision hit(AiMessage response, String reason, double similarity, String keyHash) {
        return new SemanticCacheDecision(SemanticCacheDecisionStatus.HIT, Optional.of(response), reason, similarity, keyHash);
    }

    public static SemanticCacheDecision withoutResponse(SemanticCacheDecisionStatus status, String reason, double similarity, String keyHash) {
        return new SemanticCacheDecision(status, Optional.empty(), reason, similarity, keyHash);
    }
}
