package com.xbank.opf.party.domain.model;

import java.time.Instant;

/**
 * Transactional outbox event emitted atomically on evt.of.consent.v1 when an Ozone Connect consent lifecycle event updates local state.
 */
public record ConsentLifecycleOutboxEvent(
        String outboxEventId,
        String topic,
        String sourceEventId,
        String consentId,
        ConsentLifecycleState previousState,
        ConsentLifecycleState newState,
        String reason,
        Instant emittedAt
) {
    public static final String TOPIC_CONSENT_V1 = "evt.of.consent.v1";
}
