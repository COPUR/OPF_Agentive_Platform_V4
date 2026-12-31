package com.xbank.opf.party.domain.model;

import java.time.Instant;

/**
 * Response returned for Ozone Connect POST /consent/event and PATCH /consent/event/{consentId}.
 */
public record ConsentLifecycleEventResult(
        String eventId,
        String consentId,
        ConsentLifecycleState state,
        boolean duplicate,
        String outboxEventId,
        Instant processedAt
) {}
