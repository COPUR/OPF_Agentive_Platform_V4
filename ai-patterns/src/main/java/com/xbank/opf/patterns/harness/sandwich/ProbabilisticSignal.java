package com.xbank.opf.patterns.harness.sandwich;

public record ProbabilisticSignal(
        String source,
        double confidence,
        boolean schemaValid,
        boolean policySafe,
        boolean piiSafe,
        boolean memoryTrusted,
        boolean sideEffectRequested
) {
    public ProbabilisticSignal {
        if (source == null || source.isBlank()) {
            throw new IllegalArgumentException("source is required");
        }
        if (confidence < 0.0 || confidence > 1.0) {
            throw new IllegalArgumentException("confidence must be between 0.0 and 1.0");
        }
    }
}
