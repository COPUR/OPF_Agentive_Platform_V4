package com.xbank.opf.party.domain.model;

import java.time.Instant;

/**
 * Immutable measured Ozone Connect traffic sample (synthetic probe or live API Hub request).
 */
public record OzoneTrafficSample(
        String sampleId,
        String endpoint,
        OzoneTrafficSource trafficSource,
        int statusCode,
        long responseTimeMs,
        boolean dataQualityValid,
        String releaseId,
        Instant observedAt
) {

    public OzoneTrafficSample {
        sampleId = requireText("sampleId", sampleId);
        endpoint = requireText("endpoint", endpoint);
        if (trafficSource == null) {
            throw OzoneSloException.badRequest("INVALID_OZONE_SAMPLE", "trafficSource is required");
        }
        if (statusCode < 100 || statusCode > 599) {
            throw OzoneSloException.badRequest(
                    "INVALID_OZONE_SAMPLE",
                    "statusCode must be between 100 and 599"
            );
        }
        if (responseTimeMs < 0L) {
            throw OzoneSloException.badRequest(
                    "INVALID_OZONE_SAMPLE",
                    "responseTimeMs must be >= 0"
            );
        }
        if (observedAt == null) {
            throw OzoneSloException.badRequest("INVALID_OZONE_SAMPLE", "observedAt is required");
        }
        releaseId = (releaseId == null || releaseId.isBlank()) ? null : releaseId.trim();
    }

    public boolean isAvailable() {
        return statusCode < 500;
    }

    public boolean isServerError() {
        return statusCode >= 500;
    }

    private static String requireText(String field, String value) {
        if (value == null || value.isBlank()) {
            throw OzoneSloException.badRequest("INVALID_OZONE_SAMPLE", field + " must not be blank");
        }
        return value.trim();
    }
}
