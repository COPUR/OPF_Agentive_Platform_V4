package com.xbank.opf.party.domain.model;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/**
 * Pure domain command for Open Finance payment initiation bound to a single-use consent (OPF-87).
 */
public record PaymentInitiationBindingRequest(
        String consentId,
        String idempotencyKey,
        String creditorAccount,
        BigDecimal amount,
        String currency,
        String clientId,
        String boundConsentId,
        String interactionId
) {
    public String payloadFingerprint() {
        String normalized = safe(consentId) + "|"
                + safe(creditorAccount) + "|"
                + (amount == null ? "" : amount.stripTrailingZeros().toPlainString()) + "|"
                + safe(currency).toUpperCase();
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(normalized.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 unavailable", ex);
        }
    }

    private static String safe(String value) {
        return value == null ? "" : value.trim();
    }
}
