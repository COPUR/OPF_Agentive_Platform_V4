package com.xbank.opf.party.domain.model;

import java.time.Instant;

/**
 * Receipt returned when a synthetic or live Ozone Connect traffic sample is recorded.
 */
public record OzoneSampleIngestionReceipt(
        String sampleId,
        String endpoint,
        OzoneEndpointGroup endpointGroup,
        OzoneTrafficSource trafficSource,
        boolean duplicate,
        int hotPathQueryCount,
        Instant acceptedAt
) {
}
