package com.xbank.opf.party.domain.model;

import java.time.Instant;

/**
 * Sanitized public client certificate metadata extracted at the mTLS boundary (zero private key or token secrets).
 */
public record PresentedCertificateMetadata(
        String thumbprintX5tS256,
        String certificateSource,
        String peerPrincipal,
        String subjectDn,
        String issuerDn,
        String serialNumber,
        Instant notBefore,
        Instant notAfter
) {}
