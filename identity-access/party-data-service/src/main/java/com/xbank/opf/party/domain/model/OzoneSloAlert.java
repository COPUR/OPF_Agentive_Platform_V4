package com.xbank.opf.party.domain.model;

import java.time.Instant;
import java.util.List;

/**
 * Alert raised when an Ozone Connect service-level breach is detected, including automatic rollback evidence.
 */
public record OzoneSloAlert(
        String alertId,
        String severity,
        List<String> breachedEndpoints,
        List<String> breachedMetrics,
        String releaseId,
        boolean automaticRollbackTriggered,
        RolloutStageState previousRolloutStage,
        RolloutStageState currentRolloutStage,
        boolean featureFlagEnabled,
        Instant raisedAt
) {
    public OzoneSloAlert {
        breachedEndpoints = breachedEndpoints == null ? List.of() : List.copyOf(breachedEndpoints);
        breachedMetrics = breachedMetrics == null ? List.of() : List.copyOf(breachedMetrics);
    }
}
