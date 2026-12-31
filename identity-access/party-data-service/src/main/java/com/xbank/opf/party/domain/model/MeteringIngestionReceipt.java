package com.xbank.opf.party.domain.model;

import java.time.Instant;

/**
 * Receipt returned when a completed TPP API call event is accepted for asynchronous aggregation.
 */
public record MeteringIngestionReceipt(
        String eventId,
        String tppId,
        String endpoint,
        String billingPeriod,
        MeteringCallOutcome outcome,
        MeteringRecordState state,
        boolean duplicate,
        int hotPathQueryCount,
        Instant acceptedAt
) {
}
