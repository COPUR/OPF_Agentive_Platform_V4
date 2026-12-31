package com.xbank.opf.party.domain.model;

import java.time.Instant;
import java.util.regex.Pattern;

/**
 * Immutable completed API call metering event emitted asynchronously off the gateway hot path.
 */
public record ApiCallUsageEvent(
        String eventId,
        String tppId,
        String endpoint,
        String billingPeriod,
        MeteringCallOutcome outcome,
        int statusCode,
        long latencyMs,
        Instant occurredAt
) {

    private static final Pattern BILLING_PERIOD_PATTERN = Pattern.compile("^\\d{4}-(0[1-9]|1[0-2])$");

    public ApiCallUsageEvent {
        eventId = requireText("eventId", eventId);
        tppId = requireText("tppId", tppId);
        endpoint = requireText("endpoint", endpoint);
        billingPeriod = validateBillingPeriod(billingPeriod);
        if (outcome == null) {
            throw ApiUsageMeteringException.badRequest("INVALID_METERING_EVENT", "outcome is required");
        }
        if (statusCode < 100 || statusCode > 599) {
            throw ApiUsageMeteringException.badRequest(
                    "INVALID_METERING_EVENT",
                    "statusCode must be between 100 and 599"
            );
        }
        if (latencyMs < 0L) {
            throw ApiUsageMeteringException.badRequest(
                    "INVALID_METERING_EVENT",
                    "latencyMs must be >= 0"
            );
        }
        if (occurredAt == null) {
            throw ApiUsageMeteringException.badRequest("INVALID_METERING_EVENT", "occurredAt is required");
        }
    }

    public static String validateBillingPeriod(String billingPeriod) {
        String trimmed = requireText("billingPeriod", billingPeriod);
        if (!BILLING_PERIOD_PATTERN.matcher(trimmed).matches()) {
            throw ApiUsageMeteringException.badRequest(
                    "INVALID_METERING_EVENT",
                    "billingPeriod must match YYYY-MM (01..12), got: " + trimmed
            );
        }
        return trimmed;
    }

    private static String requireText(String field, String value) {
        if (value == null || value.isBlank()) {
            throw ApiUsageMeteringException.badRequest("INVALID_METERING_EVENT", field + " must not be blank");
        }
        return value.trim();
    }
}
