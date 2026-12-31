package com.xbank.opf.party.domain.model;

import java.time.Instant;

/**
 * Deterministic result for Ozone Connect v2.1 POST /consent/action/validate.
 */
public record ConsentActionValidationResult(
        String consentId,
        boolean accepted,
        String status,
        String reasonCode,
        String reasonMessage,
        Instant validatedAt
) {}
