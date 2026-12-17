package com.xbank.opf.party.domain.model;

import java.time.Instant;

public record InsuranceWebhookEvent(
        String eventId,
        String ceId,
        String ceType,
        String traceparent,
        String hmacSignature,
        String deliveryStatus,
        int attemptCount,
        Instant emittedAt
) {
}
