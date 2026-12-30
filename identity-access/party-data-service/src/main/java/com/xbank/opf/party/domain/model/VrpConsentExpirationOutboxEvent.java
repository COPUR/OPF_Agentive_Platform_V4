package com.xbank.opf.party.domain.model;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;

/**
 * Transactional outbox event emitted atomically on evt.of.consent.v1 when a VRP consent
 * enters the < 7 days expiration warning window.
 */
public record VrpConsentExpirationOutboxEvent(
        String eventId,
        String topic,
        String status,
        String consentId,
        long remainingDays,
        BigDecimal recommendedPeriodicLimit,
        BigDecimal recommendedMaxSinglePayment,
        String currency,
        long mandateVersion,
        Instant occurredAt
) {
    public static final String TOPIC_CONSENT_V1 = "evt.of.consent.v1";
    public static final String STATUS_CONSENT_EXPIRATION_WARNING_EMITTED = "CONSENT_EXPIRATION_WARNING_EMITTED";

    public VrpConsentExpirationOutboxEvent {
        Objects.requireNonNull(eventId, "eventId is required");
        Objects.requireNonNull(topic, "topic is required");
        Objects.requireNonNull(status, "status is required");
        Objects.requireNonNull(consentId, "consentId is required");
        Objects.requireNonNull(recommendedPeriodicLimit, "recommendedPeriodicLimit is required");
        Objects.requireNonNull(recommendedMaxSinglePayment, "recommendedMaxSinglePayment is required");
        Objects.requireNonNull(currency, "currency is required");
        Objects.requireNonNull(occurredAt, "occurredAt is required");
    }
}
