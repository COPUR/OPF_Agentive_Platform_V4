package com.xbank.opf.party.domain.model;

import java.time.Instant;

/**
 * Result of decrypting an AES-256-GCM compact JWE PII payload received from Nebras CAAP.
 */
public record CaapDecryptedPiiResult(
        String purpose,
        String decryptedPayload,
        Instant decryptedAt
) {}
