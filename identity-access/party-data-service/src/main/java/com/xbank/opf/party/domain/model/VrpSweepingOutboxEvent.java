package com.xbank.opf.party.domain.model;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;

/**
 * Transactional outbox event emitted atomically on evt.of.consent.v1 when an automated VRP sweep executes.
 */
public record VrpSweepingOutboxEvent(
        String eventId,
        String topic,
        String status,
        String consentId,
        String targetAccountId,
        BigDecimal sweepAmount,
        String currency,
        long mandateVersion,
        Instant occurredAt
) {
    public static final String TOPIC_CONSENT_V1 = "evt.of.consent.v1";
    public static final String STATUS_SWEEPING_PAYMENT_INITIATED = "SWEEPING_PAYMENT_INITIATED";

    public VrpSweepingOutboxEvent {
        Objects.requireNonNull(eventId, "eventId is required");
        Objects.requireNonNull(topic, "topic is required");
        Objects.requireNonNull(status, "status is required");
        Objects.requireNonNull(consentId, "consentId is required");
        Objects.requireNonNull(targetAccountId, "targetAccountId is required");
        Objects.requireNonNull(sweepAmount, "sweepAmount is required");
        Objects.requireNonNull(currency, "currency is required");
        Objects.requireNonNull(occurredAt, "occurredAt is required");
    }
}
