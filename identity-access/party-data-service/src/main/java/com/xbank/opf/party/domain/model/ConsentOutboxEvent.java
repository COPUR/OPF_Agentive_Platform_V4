package com.xbank.opf.party.domain.model;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;

/**
 * Transactional outbox event emitted atomically on topic evt.of.consent.v1 with updated VRP period balance.
 */
public record ConsentOutboxEvent(
        String eventId,
        String topic,
        String consentId,
        String paymentId,
        String periodKey,
        BigDecimal cumulativeSpentAmount,
        BigDecimal remainingBalance,
        String currency,
        Instant occurredAt
) {
    public static final String TOPIC_CONSENT_V1 = "evt.of.consent.v1";

    public ConsentOutboxEvent {
        Objects.requireNonNull(eventId, "eventId is required");
        Objects.requireNonNull(topic, "topic is required");
        Objects.requireNonNull(consentId, "consentId is required");
        Objects.requireNonNull(paymentId, "paymentId is required");
        Objects.requireNonNull(periodKey, "periodKey is required");
        Objects.requireNonNull(cumulativeSpentAmount, "cumulativeSpentAmount is required");
        Objects.requireNonNull(remainingBalance, "remainingBalance is required");
        Objects.requireNonNull(currency, "currency is required");
        Objects.requireNonNull(occurredAt, "occurredAt is required");
    }
}
