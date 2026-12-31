package com.xbank.opf.party.domain.model;

import java.time.Instant;

/**
 * Control Record representing the current staged release rollout state and feature-flag kill switch.
 */
public record ReleaseRolloutControlRecord(
        String releaseId,
        RolloutStageState stage,
        boolean featureFlagEnabled,
        String rollbackReason,
        Instant updatedAt
) {
}
