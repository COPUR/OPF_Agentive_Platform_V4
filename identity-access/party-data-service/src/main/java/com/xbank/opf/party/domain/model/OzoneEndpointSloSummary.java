package com.xbank.opf.party.domain.model;

import java.util.List;

/**
 * Per-endpoint service-level compliance summary for Ozone Connect endpoints.
 */
public record OzoneEndpointSloSummary(
        String endpoint,
        OzoneEndpointGroup endpointGroup,
        long totalSamples,
        long syntheticSamples,
        long liveSamples,
        double availabilityPct,
        long p95ResponseTimeMs,
        double errorRatePct,
        double dataQualityPct,
        boolean compliant,
        List<String> breachedMetrics
) {
    public OzoneEndpointSloSummary {
        breachedMetrics = breachedMetrics == null ? List.of() : List.copyOf(breachedMetrics);
    }
}
