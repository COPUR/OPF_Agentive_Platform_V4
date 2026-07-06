package com.xbank.opf.patterns.harness.sandwich;

import java.util.List;

public record DeterministicSandwichDecision(
        SandwichDecisionStatus status,
        String reason,
        String deterministicAction,
        double confidence,
        List<String> evidenceCodes
) {
    public DeterministicSandwichDecision {
        if (status == null) {
            throw new IllegalArgumentException("status is required");
        }
        if (reason == null || reason.isBlank()) {
            throw new IllegalArgumentException("reason is required");
        }
        if (deterministicAction == null || deterministicAction.isBlank()) {
            throw new IllegalArgumentException("deterministicAction is required");
        }
        if (confidence < 0.0 || confidence > 1.0) {
            throw new IllegalArgumentException("confidence must be between 0.0 and 1.0");
        }
        evidenceCodes = List.copyOf(evidenceCodes == null ? List.of() : evidenceCodes);
    }
}
