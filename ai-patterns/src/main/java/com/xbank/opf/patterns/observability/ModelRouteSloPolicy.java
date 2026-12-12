package com.xbank.opf.patterns.observability;

import java.math.BigDecimal;
import java.util.Objects;

public record ModelRouteSloPolicy(
        String modelRoute,
        long maxP95LatencyMs,
        double minAvailabilityRatio,
        BigDecimal maxAvgCostPerCallUsd
) {
    public ModelRouteSloPolicy {
        if (modelRoute == null || modelRoute.isBlank()) {
            throw new IllegalArgumentException("modelRoute is required");
        }
        if (maxP95LatencyMs <= 0) {
            throw new IllegalArgumentException("maxP95LatencyMs must be > 0");
        }
        if (minAvailabilityRatio <= 0.0 || minAvailabilityRatio > 1.0) {
            throw new IllegalArgumentException("minAvailabilityRatio must be in (0.0, 1.0]");
        }
        Objects.requireNonNull(maxAvgCostPerCallUsd, "maxAvgCostPerCallUsd is required");
        if (maxAvgCostPerCallUsd.signum() < 0) {
            throw new IllegalArgumentException("maxAvgCostPerCallUsd must be >= 0");
        }
    }
}
