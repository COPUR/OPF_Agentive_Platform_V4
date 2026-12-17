package com.xbank.opf.party.domain.model;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.Locale;

public record FxQuote(
        String quoteId,
        String consentId,
        String idempotencyKey,
        String corridor,
        String sourceCurrency,
        String targetCurrency,
        BigDecimal sourceAmount,
        BigDecimal exchangeRate,
        BigDecimal targetAmount,
        BigDecimal feeAmount,
        String nebrasSpecVersion,
        String status,
        String requestFingerprint,
        Instant expiresAt,
        Instant createdAt
) {
    public FxQuote {
        quoteId = requireNonBlank(quoteId, "quoteId");
        consentId = requireNonBlank(consentId, "consentId");
        idempotencyKey = requireNonBlank(idempotencyKey, "idempotencyKey");
        corridor = requireNonBlank(corridor, "corridor").toUpperCase(Locale.ROOT);
        sourceCurrency = requireCurrency(sourceCurrency, "sourceCurrency");
        targetCurrency = requireCurrency(targetCurrency, "targetCurrency");
        sourceAmount = requirePositive(sourceAmount, "sourceAmount");
        exchangeRate = requirePositive(exchangeRate, "exchangeRate");
        targetAmount = requirePositive(targetAmount, "targetAmount");
        if (feeAmount == null || feeAmount.signum() < 0) {
            throw new IllegalArgumentException("feeAmount must be non-negative");
        }
        nebrasSpecVersion = requireNonBlank(nebrasSpecVersion, "nebrasSpecVersion");
        status = requireNonBlank(status, "status");
        requestFingerprint = requireNonBlank(requestFingerprint, "requestFingerprint");
        if (expiresAt == null || createdAt == null) {
            throw new IllegalArgumentException("Quote timestamps are required");
        }
    }

    public static String computeRequestFingerprint(
            String corridor,
            String sourceCurrency,
            String targetCurrency,
            BigDecimal sourceAmount
    ) {
        String c = requireNonBlank(corridor, "corridor").toUpperCase(Locale.ROOT);
        String src = requireCurrency(sourceCurrency, "sourceCurrency");
        String tgt = requireCurrency(targetCurrency, "targetCurrency");
        BigDecimal amt = requirePositive(sourceAmount, "sourceAmount");
        return sha256Hex(c + "|" + src + "|" + tgt + "|" + amt.stripTrailingZeros().toPlainString());
    }

    public boolean isExpired(Instant now) {
        return !now.isBefore(expiresAt);
    }

    private static BigDecimal requirePositive(BigDecimal value, String field) {
        if (value == null || value.signum() <= 0) {
            throw new IllegalArgumentException(field + " must be positive");
        }
        return value;
    }

    private static String requireCurrency(String value, String field) {
        String norm = requireNonBlank(value, field).toUpperCase(Locale.ROOT);
        if (norm.length() != 3) {
            throw new IllegalArgumentException(field + " must be an ISO 4217 3-letter code");
        }
        return norm;
    }

    private static String requireNonBlank(String value, String field) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(field + " is required");
        }
        return value.trim();
    }

    private static String sha256Hex(String payload) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(payload.getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder(hash.length * 2);
            for (byte b : hash) {
                hex.append(Character.forDigit((b >>> 4) & 0xF, 16));
                hex.append(Character.forDigit(b & 0xF, 16));
            }
            return hex.toString();
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 unavailable", ex);
        }
    }
}
