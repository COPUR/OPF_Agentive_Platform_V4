package com.xbank.opf.party.domain.model;

import java.time.Instant;

/**
 * Response contract for Ozone Connect v2.1 GET /hello and GET /hello-mtls.
 */
public record OzoneConnectHelloResponse(
        String status,
        String service,
        String ozoneConnectVersion,
        boolean mtlsVerified,
        long responseTimePolicyMs,
        Instant timestamp
) {}
