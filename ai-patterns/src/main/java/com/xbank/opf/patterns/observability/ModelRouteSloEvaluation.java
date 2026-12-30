package com.xbank.opf.patterns.observability;

import java.util.List;

public record ModelRouteSloEvaluation(
        String modelRoute,
        int sampleCount,
        long p95LatencyMs,
        double availabilityRatio,
        boolean sloMet,
        List<String> breachReasons
) {
    public ModelRouteSloEvaluation {
        breachReasons = breachReasons == null ? List.of() : List.copyOf(breachReasons);
    }
}
