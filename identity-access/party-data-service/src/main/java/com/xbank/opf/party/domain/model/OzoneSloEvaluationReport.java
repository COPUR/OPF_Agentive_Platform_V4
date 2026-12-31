package com.xbank.opf.party.domain.model;

import java.time.Instant;
import java.util.List;

/**
 * Aggregate evaluation report comparing synthetic and live Ozone Connect traffic against published service levels.
 */
public record OzoneSloEvaluationReport(
        String reportId,
        boolean overallCompliant,
        OzoneServiceLevelPolicy policy,
        long totalSamples,
        long syntheticSamples,
        long liveSamples,
        double overallAvailabilityPct,
        long overallP95ResponseTimeMs,
        double overallErrorRatePct,
        double overallDataQualityPct,
        List<OzoneEndpointSloSummary> endpointSummaries,
        ReleaseRolloutControlRecord rolloutState,
        List<OzoneSloAlert> alertsRaised,
        Instant evaluatedAt
) {
    public OzoneSloEvaluationReport {
        endpointSummaries = endpointSummaries == null ? List.of() : List.copyOf(endpointSummaries);
        alertsRaised = alertsRaised == null ? List.of() : List.copyOf(alertsRaised);
    }
}
