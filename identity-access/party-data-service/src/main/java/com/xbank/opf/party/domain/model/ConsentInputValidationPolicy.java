package com.xbank.opf.party.domain.model;

/**
 * Immutable bounded input-validation policy governing Open Finance consent scope validation,
 * identifier hygiene, header bounds, duplicate scope rejection, strict traceparent mode,
 * and the Layer 3 input-validation feature kill switch (OPF-154).
 */
public record ConsentInputValidationPolicy(
        boolean enabled,
        int maxConsentIdLength,
        int maxAccountIdLength,
        int maxInteractionIdLength,
        int maxScopeLength,
        int maxScopeTokens,
        int maxIdempotencyKeyLength,
        boolean rejectDuplicateScopes,
        boolean strictTraceparent
) {
    public static final int MIN_IDENTIFIER_LENGTH = 16;
    public static final int MAX_IDENTIFIER_LENGTH = 256;
    public static final int MIN_SCOPE_LENGTH = 16;
    public static final int MAX_SCOPE_LENGTH = 1024;
    public static final int MIN_SCOPE_TOKENS = 1;
    public static final int MAX_SCOPE_TOKENS = 32;

    public static final int DEFAULT_MAX_CONSENT_ID_LENGTH = 128;
    public static final int DEFAULT_MAX_ACCOUNT_ID_LENGTH = 128;
    public static final int DEFAULT_MAX_INTERACTION_ID_LENGTH = 128;
    public static final int DEFAULT_MAX_SCOPE_LENGTH = 256;
    public static final int DEFAULT_MAX_SCOPE_TOKENS = 9;
    public static final int DEFAULT_MAX_IDEMPOTENCY_KEY_LENGTH = 128;

    public ConsentInputValidationPolicy {
        validateRange("maxConsentIdLength", maxConsentIdLength, MIN_IDENTIFIER_LENGTH, MAX_IDENTIFIER_LENGTH);
        validateRange("maxAccountIdLength", maxAccountIdLength, MIN_IDENTIFIER_LENGTH, MAX_IDENTIFIER_LENGTH);
        validateRange("maxInteractionIdLength", maxInteractionIdLength, MIN_IDENTIFIER_LENGTH, MAX_IDENTIFIER_LENGTH);
        validateRange("maxScopeLength", maxScopeLength, MIN_SCOPE_LENGTH, MAX_SCOPE_LENGTH);
        validateRange("maxScopeTokens", maxScopeTokens, MIN_SCOPE_TOKENS, MAX_SCOPE_TOKENS);
        validateRange("maxIdempotencyKeyLength", maxIdempotencyKeyLength, MIN_IDENTIFIER_LENGTH, MAX_IDENTIFIER_LENGTH);
    }

    public static ConsentInputValidationPolicy defaults() {
        return new ConsentInputValidationPolicy(
                true,
                DEFAULT_MAX_CONSENT_ID_LENGTH,
                DEFAULT_MAX_ACCOUNT_ID_LENGTH,
                DEFAULT_MAX_INTERACTION_ID_LENGTH,
                DEFAULT_MAX_SCOPE_LENGTH,
                DEFAULT_MAX_SCOPE_TOKENS,
                DEFAULT_MAX_IDEMPOTENCY_KEY_LENGTH,
                true,
                false
        );
    }

    private static void validateRange(String field, int value, int min, int max) {
        if (value < min || value > max) {
            throw new IllegalArgumentException(field + " must be between " + min + " and " + max);
        }
    }
}
