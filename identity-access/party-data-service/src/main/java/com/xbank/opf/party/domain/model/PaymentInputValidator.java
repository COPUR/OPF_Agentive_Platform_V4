package com.xbank.opf.party.domain.model;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;

/**
 * Pure, stateless, O(n) single-pass domain input validator for Open Finance PISP payment initiation
 * consent binding requests: ISO 13616 IBAN structure and streaming ISO 7064 Mod-97 checksum,
 * ISO 4217 currency allowlist, bounded payment amount & decimal scale with scientific-exponent
 * DoS protection, identifier/header hygiene, and W3C traceparent checks (OPF-155).
 */
public final class PaymentInputValidator {

    private static final int MIN_IBAN_LENGTH = 15;
    private static final int MAX_IBAN_LENGTH = 34;
    private static final int MAX_TRACEPARENT_RAW_LENGTH = 128;
    private static final int MAX_SAFE_SCALE_ABS = 20;
    private static final int MAX_SAFE_PRECISION = 24;

    private final PaymentInputValidationPolicy policy;

    public PaymentInputValidator(PaymentInputValidationPolicy policy) {
        this.policy = Objects.requireNonNull(policy, "policy is required");
    }

    public PaymentInputValidationPolicy policy() {
        return policy;
    }

    public Optional<PaymentInputViolation> validateConsentId(String rawConsentId, boolean blankAsInvalidRequest) {
        if (rawConsentId == null || rawConsentId.isBlank()) {
            String code = blankAsInvalidRequest ? "INVALID_PAYMENT_REQUEST" : "INVALID_CONSENT_ID";
            return Optional.of(new PaymentInputViolation("consentId", code, "Consent ID is required"));
        }
        if (containsControlChar(rawConsentId)) {
            return Optional.of(new PaymentInputViolation(
                    "consentId", "INVALID_CONSENT_ID", "Consent ID must not contain control characters"));
        }
        String trimmed = rawConsentId.trim();
        if (trimmed.length() > policy.maxConsentIdLength()) {
            return Optional.of(new PaymentInputViolation(
                    "consentId",
                    "INVALID_CONSENT_ID",
                    "Consent ID exceeds max length of " + policy.maxConsentIdLength()));
        }
        if (!isSafeIdentifier(trimmed)) {
            return Optional.of(new PaymentInputViolation(
                    "consentId",
                    "INVALID_CONSENT_ID",
                    "Consent ID contains invalid characters or path traversal sequence"));
        }
        return Optional.empty();
    }

    public Optional<PaymentInputViolation> validateIdempotencyKey(String rawKey, boolean blankAsKeyRequired) {
        if (rawKey == null || rawKey.isBlank()) {
            String code = blankAsKeyRequired ? "IDEMPOTENCY_KEY_REQUIRED" : "INVALID_IDEMPOTENCY_KEY";
            return Optional.of(new PaymentInputViolation(
                    "idempotencyKey", code, "Idempotency-Key header is required for payment initiation"));
        }
        if (containsControlChar(rawKey)) {
            return Optional.of(new PaymentInputViolation(
                    "idempotencyKey", "INVALID_IDEMPOTENCY_KEY", "Idempotency-Key must not contain control characters"));
        }
        String trimmed = rawKey.trim();
        if (trimmed.length() > policy.maxIdempotencyKeyLength() || !isSafeIdentifier(trimmed)) {
            return Optional.of(new PaymentInputViolation(
                    "idempotencyKey",
                    "INVALID_IDEMPOTENCY_KEY",
                    "Idempotency-Key must be 1.." + policy.maxIdempotencyKeyLength()
                            + " safe ASCII characters [A-Za-z0-9._:-] without path traversal"));
        }
        return Optional.empty();
    }

    public Optional<PaymentInputViolation> validateCreditorAccount(
            String rawCreditorAccount,
            boolean blankAsInvalidRequest
    ) {
        if (rawCreditorAccount == null || rawCreditorAccount.isBlank()) {
            String code = blankAsInvalidRequest ? "INVALID_PAYMENT_REQUEST" : "INVALID_CREDITOR_ACCOUNT";
            return Optional.of(new PaymentInputViolation("creditorAccount", code, "Creditor IBAN is required"));
        }
        if (containsControlChar(rawCreditorAccount)) {
            return Optional.of(new PaymentInputViolation(
                    "creditorAccount", "INVALID_CREDITOR_ACCOUNT", "Creditor IBAN must not contain control characters"));
        }
        String normalized = rawCreditorAccount.trim().toUpperCase(Locale.ROOT);
        if (normalized.length() < MIN_IBAN_LENGTH || normalized.length() > MAX_IBAN_LENGTH) {
            return Optional.of(new PaymentInputViolation(
                    "creditorAccount",
                    "INVALID_CREDITOR_ACCOUNT",
                    "Creditor IBAN length must be between " + MIN_IBAN_LENGTH + " and " + MAX_IBAN_LENGTH + " characters"));
        }
        if (!isAsciiUpper(normalized.charAt(0))
                || !isAsciiUpper(normalized.charAt(1))
                || !isAsciiDigit(normalized.charAt(2))
                || !isAsciiDigit(normalized.charAt(3))) {
            return Optional.of(new PaymentInputViolation(
                    "creditorAccount",
                    "INVALID_CREDITOR_ACCOUNT",
                    "Creditor IBAN must begin with 2-letter ISO country code and 2 check digits"));
        }
        for (int i = 4; i < normalized.length(); i++) {
            char c = normalized.charAt(i);
            if (!isAsciiUpper(c) && !isAsciiDigit(c)) {
                return Optional.of(new PaymentInputViolation(
                        "creditorAccount",
                        "INVALID_CREDITOR_ACCOUNT",
                        "Creditor IBAN must contain only ASCII alphanumeric characters"));
            }
        }
        if (policy.requireIbanChecksum() && !isValidIbanMod97(normalized)) {
            return Optional.of(new PaymentInputViolation(
                    "creditorAccount",
                    "INVALID_CREDITOR_ACCOUNT",
                    "Creditor IBAN failed ISO 7064 Mod-97 checksum validation"));
        }
        return Optional.empty();
    }

    public Optional<PaymentInputViolation> validateAmount(BigDecimal amount, boolean nonPositiveAsInvalidRequest) {
        if (amount == null || amount.compareTo(BigDecimal.ZERO) <= 0) {
            String code = nonPositiveAsInvalidRequest ? "INVALID_PAYMENT_REQUEST" : "INVALID_PAYMENT_AMOUNT";
            return Optional.of(new PaymentInputViolation(
                    "amount", code, "Payment amount must be strictly positive"));
        }
        if (!isWithinSafeExponentBounds(amount)) {
            return Optional.of(new PaymentInputViolation(
                    "amount",
                    "INVALID_PAYMENT_AMOUNT",
                    "Payment amount exponent or precision exceeds safe bounds"));
        }
        BigDecimal normalized = amount.stripTrailingZeros();
        int effectiveScale = Math.max(0, normalized.scale());
        if (effectiveScale > policy.maxAmountScale()) {
            return Optional.of(new PaymentInputViolation(
                    "amount",
                    "INVALID_PAYMENT_AMOUNT",
                    "Payment amount decimal scale exceeds max scale of " + policy.maxAmountScale()));
        }
        if (amount.compareTo(policy.maxPaymentAmount()) > 0) {
            return Optional.of(new PaymentInputViolation(
                    "amount",
                    "INVALID_PAYMENT_AMOUNT",
                    "Payment amount exceeds maximum allowed limit of " + policy.maxPaymentAmount().toPlainString()));
        }
        return Optional.empty();
    }

    public Optional<PaymentInputViolation> validateCurrency(
            String rawCurrency,
            boolean wrongLengthAsInvalidRequest
    ) {
        if (rawCurrency == null || rawCurrency.isBlank()) {
            String code = wrongLengthAsInvalidRequest ? "INVALID_PAYMENT_REQUEST" : "INVALID_CURRENCY";
            return Optional.of(new PaymentInputViolation("currency", code, "Currency code is required"));
        }
        if (containsControlChar(rawCurrency)) {
            return Optional.of(new PaymentInputViolation(
                    "currency", "INVALID_CURRENCY", "Currency code must not contain control characters"));
        }
        String trimmed = rawCurrency.trim();
        if (trimmed.length() != 3) {
            String code = wrongLengthAsInvalidRequest ? "INVALID_PAYMENT_REQUEST" : "INVALID_CURRENCY";
            return Optional.of(new PaymentInputViolation(
                    "currency", code, "Currency code must be a 3-letter ISO 4217 code"));
        }
        if (!PaymentInputValidationPolicy.isAsciiIso4217Code(trimmed)) {
            return Optional.of(new PaymentInputViolation(
                    "currency", "INVALID_CURRENCY", "Currency code must consist of 3 ASCII letters"));
        }
        String upper = trimmed.toUpperCase(Locale.ROOT);
        if (!policy.allowedCurrencies().contains(upper)) {
            return Optional.of(new PaymentInputViolation(
                    "currency", "INVALID_CURRENCY", "Unsupported ISO 4217 currency code: " + upper));
        }
        return Optional.empty();
    }

    public Optional<PaymentInputViolation> validateInteractionId(String rawInteractionId) {
        if (rawInteractionId == null || rawInteractionId.isBlank()) {
            return Optional.empty();
        }
        if (containsControlChar(rawInteractionId)) {
            return Optional.of(new PaymentInputViolation(
                    "interactionId", "INVALID_INTERACTION_ID", "X-FAPI-Interaction-ID must not contain control characters"));
        }
        String trimmed = rawInteractionId.trim();
        if (trimmed.length() > policy.maxInteractionIdLength()) {
            return Optional.of(new PaymentInputViolation(
                    "interactionId",
                    "INVALID_INTERACTION_ID",
                    "X-FAPI-Interaction-ID exceeds max length of " + policy.maxInteractionIdLength()));
        }
        if (looksLikeCredentialMaterial(trimmed)) {
            return Optional.of(new PaymentInputViolation(
                    "interactionId",
                    "INVALID_INTERACTION_ID",
                    "X-FAPI-Interaction-ID must not contain credential or secret material"));
        }
        if (!isSafeIdentifier(trimmed)) {
            return Optional.of(new PaymentInputViolation(
                    "interactionId",
                    "INVALID_INTERACTION_ID",
                    "X-FAPI-Interaction-ID must use safe ASCII characters [A-Za-z0-9._:-] without path traversal"));
        }
        return Optional.empty();
    }

    public Optional<PaymentInputViolation> validateTraceparent(String rawTraceparent) {
        if (rawTraceparent == null || rawTraceparent.isBlank()) {
            return Optional.empty();
        }
        if (containsControlChar(rawTraceparent) || rawTraceparent.length() > MAX_TRACEPARENT_RAW_LENGTH) {
            return Optional.of(new PaymentInputViolation(
                    "traceparent",
                    "INVALID_TRACEPARENT",
                    "traceparent header must not contain control characters or exceed " + MAX_TRACEPARENT_RAW_LENGTH + " chars"));
        }
        if (policy.strictTraceparent() && !PaymentBindingTelemetryEvent.isValidTraceparent(rawTraceparent)) {
            return Optional.of(new PaymentInputViolation(
                    "traceparent",
                    "INVALID_TRACEPARENT",
                    "traceparent header must conform to W3C Trace Context format (00-<32hex>-<16hex>-<2hex>)"));
        }
        return Optional.empty();
    }

    public List<PaymentInputViolation> validatePreflight(PaymentInitiationBindingRequest request) {
        List<PaymentInputViolation> violations = new ArrayList<>();
        validateConsentId(request.consentId(), false).ifPresent(violations::add);
        validateIdempotencyKey(request.idempotencyKey(), true).ifPresent(violations::add);
        validateCreditorAccount(request.creditorAccount(), false).ifPresent(violations::add);
        validateAmount(request.amount(), false).ifPresent(violations::add);
        validateCurrency(request.currency(), false).ifPresent(violations::add);
        validateInteractionId(request.interactionId()).ifPresent(violations::add);
        validateTraceparent(request.traceparent()).ifPresent(violations::add);
        return List.copyOf(violations);
    }

    public static boolean isWithinSafeExponentBounds(BigDecimal amount) {
        if (amount == null) {
            return false;
        }
        int scale = amount.scale();
        return scale >= -MAX_SAFE_SCALE_ABS
                && scale <= MAX_SAFE_SCALE_ABS
                && amount.precision() <= MAX_SAFE_PRECISION;
    }

    /**
     * Streaming O(n) ISO 7064 Mod-97-10 IBAN checksum verification without allocating a BigInteger.
     */
    public static boolean isValidIbanMod97(String normalizedIban) {
        if (normalizedIban == null || normalizedIban.length() < MIN_IBAN_LENGTH || normalizedIban.length() > MAX_IBAN_LENGTH) {
            return false;
        }
        int remainder = 0;
        int len = normalizedIban.length();
        for (int i = 0; i < len; i++) {
            char c = normalizedIban.charAt((i + 4) % len);
            if (isAsciiDigit(c)) {
                remainder = (remainder * 10 + (c - '0')) % 97;
            } else if (isAsciiUpper(c)) {
                int val = c - 'A' + 10;
                remainder = (remainder * 100 + val) % 97;
            } else {
                return false;
            }
        }
        return remainder == 1;
    }

    public static String maskIban(String rawIban) {
        if (rawIban == null || rawIban.isBlank()) {
            return "";
        }
        String normalized = rawIban.trim().toUpperCase(Locale.ROOT);
        if (normalized.length() < 8) {
            return "****";
        }
        return normalized.substring(0, 4) + "****" + normalized.substring(normalized.length() - 4);
    }

    public static boolean isSafeIdentifier(String value) {
        if (value == null || value.isEmpty() || value.contains("..")) {
            return false;
        }
        for (int i = 0; i < value.length(); i++) {
            if (!isSafeIdentifierChar(value.charAt(i))) {
                return false;
            }
        }
        return true;
    }

    public static boolean containsControlChar(String value) {
        if (value == null) {
            return false;
        }
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c < 0x20 || c == 0x7F) {
                return true;
            }
        }
        return false;
    }

    public static String sanitizeForAudit(String raw) {
        if (raw == null) {
            return null;
        }
        if (containsControlChar(raw)) {
            return "[REDACTED]";
        }
        return PaymentBindingTelemetryEvent.redactSensitive(raw);
    }

    private static boolean isSafeIdentifierChar(char c) {
        return (c >= 'A' && c <= 'Z')
                || (c >= 'a' && c <= 'z')
                || (c >= '0' && c <= '9')
                || c == '.'
                || c == '_'
                || c == ':'
                || c == '-';
    }

    private static boolean isAsciiUpper(char c) {
        return c >= 'A' && c <= 'Z';
    }

    private static boolean isAsciiDigit(char c) {
        return c >= '0' && c <= '9';
    }

    private static boolean looksLikeCredentialMaterial(String trimmed) {
        String lower = trimmed.toLowerCase(Locale.ROOT);
        return lower.startsWith("bearer ")
                || lower.startsWith("dpop ")
                || trimmed.startsWith("eyJ")
                || lower.contains("token=")
                || lower.contains("secret=")
                || lower.contains("password=");
    }
}
