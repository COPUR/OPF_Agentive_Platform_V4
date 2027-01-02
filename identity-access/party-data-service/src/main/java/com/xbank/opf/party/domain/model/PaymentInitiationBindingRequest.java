package com.xbank.opf.party.domain.model;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Locale;

/**
 * Immutable payment initiation consent binding request carrying canonical SHA-256 payload fingerprinting
 * for idempotency conflict detection and optional W3C traceparent correlation (OPF-131 / OPF-148).
 */
public record PaymentInitiationBindingRequest(
        String consentId,
        String idempotencyKey,
        String creditorAccount,
        BigDecimal amount,
        String currency,
        String clientId,
        String tokenBoundConsentId,
        String interactionId,
        String traceparent
) {
    public PaymentInitiationBindingRequest(
            String consentId,
            String idempotencyKey,
            String creditorAccount,
            BigDecimal amount,
            String currency,
            String clientId,
            String tokenBoundConsentId,
            String interactionId
    ) {
        this(consentId, idempotencyKey, creditorAccount, amount, currency, clientId, tokenBoundConsentId, interactionId, null);
    }
    public String payloadFingerprint() {
        String canonicalAmount;
        if (amount == null) {
            canonicalAmount = "";
        } else if (PaymentInputValidator.isWithinSafeExponentBounds(amount)) {
            canonicalAmount = amount.stripTrailingZeros().toPlainString();
        } else {
            canonicalAmount = amount.toString();
        }
        String canonicalCurrency = currency == null ? "" : currency.trim().toUpperCase(Locale.ROOT);
        String canonicalCreditor = creditorAccount == null ? "" : creditorAccount.trim().toUpperCase(Locale.ROOT);
        String canonical = safe(consentId) + "|" + canonicalCreditor + "|" + canonicalAmount + "|" + canonicalCurrency;
        return sha256Hex(canonical);
    }

    private static String safe(String value) {
        return value == null ? "" : value.trim();
    }

    private static String sha256Hex(String input) {
        return digestHex(input, "SHA-256");
    }

    public static String digestHex(String input, String algorithm) {
        try {
            MessageDigest digest = MessageDigest.getInstance(algorithm);
            return HexFormat.of().formatHex(digest.digest(input.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("Digest algorithm unavailable: " + algorithm, ex);
        }
    }
}
