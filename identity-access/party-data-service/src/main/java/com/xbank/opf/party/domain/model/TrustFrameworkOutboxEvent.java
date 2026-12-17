package com.xbank.opf.party.domain.model;

import java.time.Instant;
import java.util.Objects;

/**
 * OPF-27 (OF-04): Outbox CloudEvents event recorded for Trust Framework & DCR state transitions.
 */
public record TrustFrameworkOutboxEvent(
        String eventId,
        String ceId,
        String ceType,
        String traceparent,
        String participantId,
        String clientId,
        String payloadJson,
        Instant occurredAt
) {
    public TrustFrameworkOutboxEvent {
        Objects.requireNonNull(eventId, "eventId is required");
        Objects.requireNonNull(ceId, "ceId is required");
        Objects.requireNonNull(ceType, "ceType is required");
        Objects.requireNonNull(participantId, "participantId is required");
        Objects.requireNonNull(payloadJson, "payloadJson is required");
        Objects.requireNonNull(occurredAt, "occurredAt is required");
    }
}
