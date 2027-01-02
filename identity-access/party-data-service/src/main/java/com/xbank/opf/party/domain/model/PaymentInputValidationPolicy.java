package com.xbank.opf.party.domain.model;

import java.math.BigDecimal;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;

/**
 * Immutable bounded input-validation policy governing Open Finance payment initiation consent
 * binding: identifier/header length limits, ISO 13616 / Mod-97 IBAN verification, ISO 4217
 * currency allowlist, payment amount bounds and decimal scale, strict traceparent mode,
 * and the Layer 3 input-validation kill switch (OPF-155).
 */
public record PaymentInputValidationPolicy(
        boolean enabled,
        int maxConsentIdLength,
        int maxIdempotencyKeyLength,
        int maxInteractionIdLength,
        BigDecimal maxPaymentAmount,
        int maxAmountScale,
        boolean requireIbanChecksum,
        Set<String> allowedCurrencies,
        boolean strictTraceparent
) {
    public static final int MIN_IDENTIFIER_LENGTH = 16;
    public static final int MAX_IDENTIFIER_LENGTH = 256;
    public static final BigDecimal HARD_MAX_PAYMENT_AMOUNT = new BigDecimal("100000000.00");
    public static final BigDecimal DEFAULT_MAX_PAYMENT_AMOUNT = new BigDecimal("1000000.00");
    public static final int MIN_AMOUNT_SCALE = 0;
    public static final int MAX_AMOUNT_SCALE = 4;
    public static final int DEFAULT_MAX_AMOUNT_SCALE = 2;
    public static final int DEFAULT_MAX_IDENTIFIER_LENGTH = 128;

    public static final Set<String> DEFAULT_ALLOWED_CURRENCIES = Set.of(
            "AED", "USD", "EUR", "GBP", "SAR", "BHD", "KWD", "OMR", "QAR"
    );

    public PaymentInputValidationPolicy {
        validateRange("maxConsentIdLength", maxConsentIdLength, MIN_IDENTIFIER_LENGTH, MAX_IDENTIFIER_LENGTH);
        validateRange("maxIdempotencyKeyLength", maxIdempotencyKeyLength, MIN_IDENTIFIER_LENGTH, MAX_IDENTIFIER_LENGTH);
        validateRange("maxInteractionIdLength", maxInteractionIdLength, MIN_IDENTIFIER_LENGTH, MAX_IDENTIFIER_LENGTH);
        Objects.requireNonNull(maxPaymentAmount, "maxPaymentAmount is required");
        if (maxPaymentAmount.compareTo(BigDecimal.ZERO) <= 0
                || maxPaymentAmount.compareTo(HARD_MAX_PAYMENT_AMOUNT) > 0) {
            throw new IllegalArgumentException(
                    "maxPaymentAmount must be > 0 and <= " + HARD_MAX_PAYMENT_AMOUNT.toPlainString());
        }
        validateRange("maxAmountScale", maxAmountScale, MIN_AMOUNT_SCALE, MAX_AMOUNT_SCALE);
        if (allowedCurrencies == null || allowedCurrencies.isEmpty()) {
            throw new IllegalArgumentException("allowedCurrencies must be non-empty");
        }
        Set<String> normalized = new LinkedHashSet<>();
        for (String raw : allowedCurrencies) {
            if (!isAsciiIso4217Code(raw)) {
                throw new IllegalArgumentException("Invalid ISO 4217 currency code in policy: " + raw);
            }
            normalized.add(raw.trim().toUpperCase(Locale.ROOT));
        }
        allowedCurrencies = Collections.unmodifiableSet(normalized);
    }

    public static PaymentInputValidationPolicy defaults() {
        return new PaymentInputValidationPolicy(
                true,
                DEFAULT_MAX_IDENTIFIER_LENGTH,
                DEFAULT_MAX_IDENTIFIER_LENGTH,
                DEFAULT_MAX_IDENTIFIER_LENGTH,
                DEFAULT_MAX_PAYMENT_AMOUNT,
                DEFAULT_MAX_AMOUNT_SCALE,
                true,
                DEFAULT_ALLOWED_CURRENCIES,
                false
        );
    }

    public static boolean isAsciiIso4217Code(String candidate) {
        if (candidate == null) {
            return false;
        }
        String trimmed = candidate.trim();
        if (trimmed.length() != 3) {
            return false;
        }
        for (int i = 0; i < 3; i++) {
            char c = trimmed.charAt(i);
            if (!((c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z'))) {
                return false;
            }
        }
        return true;
    }

    private static void validateRange(String field, int value, int min, int max) {
        if (value < min || value > max) {
            throw new IllegalArgumentException(field + " must be between " + min + " and " + max);
        }
    }
}
