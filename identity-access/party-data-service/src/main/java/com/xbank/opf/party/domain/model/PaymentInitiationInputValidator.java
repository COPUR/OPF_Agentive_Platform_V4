package com.xbank.opf.party.domain.model;

import java.math.BigDecimal;
import java.util.Currency;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * Pure domain input validator for Open Finance payment initiation consent binding requests (OPF-138).
 * Enforces bounded safe identifiers, ISO 13616 IBAN format, ISO 4217 currency codes,
 * currency-specific decimal scale limits, and configurable single-payment ceilings.
 */
public final class PaymentInitiationInputValidator {

    public static final BigDecimal DEFAULT_MAX_SINGLE_AMOUNT = new BigDecimal("10000000.00");

    private static final Pattern SAFE_IDENTIFIER_PATTERN = Pattern.compile("^[A-Za-z0-9._:-]{1,128}$");
    private static final Pattern IBAN_PATTERN = Pattern.compile("^[A-Z]{2}[0-9]{2}[A-Z0-9]{11,30}$");
    private static final Pattern ISO_CURRENCY_PATTERN = Pattern.compile("^[A-Z]{3}$");

    private final BigDecimal maxSingleAmount;

    public PaymentInitiationInputValidator() {
        this(DEFAULT_MAX_SINGLE_AMOUNT);
    }

    public PaymentInitiationInputValidator(BigDecimal maxSingleAmount) {
        if (maxSingleAmount == null || maxSingleAmount.compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException("maxSingleAmount must be positive");
        }
        this.maxSingleAmount = maxSingleAmount;
    }

    public BigDecimal maxSingleAmount() {
        return maxSingleAmount;
    }

    public Optional<ValidationFailure> validate(
            String consentId,
            String idempotencyKey,
            String creditorAccount,
            BigDecimal amount,
            String currency,
            String interactionId
    ) {
        if (!SAFE_IDENTIFIER_PATTERN.matcher(consentId).matches()) {
            return Optional.of(new ValidationFailure(
                    "INVALID_CONSENT_ID",
                    "Consent ID must be 1-128 characters matching [A-Za-z0-9._:-]"
            ));
        }
        if (!SAFE_IDENTIFIER_PATTERN.matcher(idempotencyKey).matches()) {
            return Optional.of(new ValidationFailure(
                    "INVALID_IDEMPOTENCY_KEY",
                    "Idempotency-Key must be 1-128 characters matching [A-Za-z0-9._:-]"
            ));
        }
        if (interactionId != null && !SAFE_IDENTIFIER_PATTERN.matcher(interactionId).matches()) {
            return Optional.of(new ValidationFailure(
                    "INVALID_INTERACTION_ID",
                    "X-FAPI-Interaction-ID must be 1-128 characters matching [A-Za-z0-9._:-]"
            ));
        }
        String normalizedIban = creditorAccount.toUpperCase(Locale.ROOT);
        if (!IBAN_PATTERN.matcher(normalizedIban).matches()) {
            return Optional.of(new ValidationFailure(
                    "INVALID_CREDITOR_ACCOUNT",
                    "Creditor account must be a valid ISO 13616 IBAN"
            ));
        }
        String normalizedCurrency = currency.toUpperCase(Locale.ROOT);
        Currency isoCurrency = resolveIsoCurrency(normalizedCurrency);
        if (isoCurrency == null) {
            return Optional.of(new ValidationFailure(
                    "INVALID_CURRENCY_CODE",
                    "Currency must be a valid ISO 4217 code"
            ));
        }
        int maxFractionDigits = Math.max(0, isoCurrency.getDefaultFractionDigits());
        int actualScale = Math.max(0, amount.scale());
        if (actualScale > maxFractionDigits) {
            return Optional.of(new ValidationFailure(
                    "INVALID_AMOUNT_SCALE",
                    "Amount decimal scale exceeds ISO 4217 minor units for " + normalizedCurrency
            ));
        }
        if (amount.compareTo(maxSingleAmount) > 0) {
            return Optional.of(new ValidationFailure(
                    "AMOUNT_EXCEEDS_LIMIT",
                    "Payment amount exceeds configured single-payment limit of " + maxSingleAmount.toPlainString()
            ));
        }
        return Optional.empty();
    }

    private static Currency resolveIsoCurrency(String normalizedCurrency) {
        if (!ISO_CURRENCY_PATTERN.matcher(normalizedCurrency).matches()) {
            return null;
        }
        try {
            return Currency.getInstance(normalizedCurrency);
        } catch (IllegalArgumentException ex) {
            return null;
        }
    }

    public record ValidationFailure(String reasonCode, String message) {
    }
}
