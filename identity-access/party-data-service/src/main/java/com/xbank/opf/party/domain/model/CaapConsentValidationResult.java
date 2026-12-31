package com.xbank.opf.party.domain.model;

import java.time.Instant;
import java.util.List;

/**
 * Deterministic CAAP consent validation verdict confirming active registration, verified challenge, and authorised consent.
 */
public record CaapConsentValidationResult(
        String consentId,
        String customerId,
        boolean valid,
        String consentStatus,
        String challengeId,
        List<String> selectedAccountIds,
        List<String> selectedPolicyIds,
        Instant validatedAt
) {}
