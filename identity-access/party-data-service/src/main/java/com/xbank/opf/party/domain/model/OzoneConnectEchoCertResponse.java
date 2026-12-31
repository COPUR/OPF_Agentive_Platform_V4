package com.xbank.opf.party.domain.model;

import java.time.Instant;

/**
 * Sanitized public certificate echo response for Ozone Connect v2.1 GET /echo-cert (zero secrets exposed).
 */
public record OzoneConnectEchoCertResponse(
        boolean verified,
        String thumbprintX5tS256,
        String certificateSource,
        String peerPrincipal,
        String subjectDn,
        String issuerDn,
        String serialNumber,
        Instant notBefore,
        Instant notAfter,
        long responseTimePolicyMs,
        Instant timestamp
) {}
