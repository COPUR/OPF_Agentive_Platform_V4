package com.xbank.opf.party.domain.model;

import java.util.HashSet;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Pure-Java fail-closed input validator for Open Finance consent scope enforcement (OPF-137).
 * Guards against path traversal, CRLF/header injection, control characters, duplicate scope tokens,
 * and oversized payloads before domain state or downstream ports are touched.
 */
public final class ConsentScopeInputValidator {

    public static final int MAX_CONSENT_ID_LENGTH = 128;
    public static final int MAX_ACCOUNT_ID_LENGTH = 64;
    public static final int MAX_INTERACTION_ID_LENGTH = 128;
    public static final int MAX_CLIENT_ID_LENGTH = 128;
    public static final int MAX_SCOPE_TEXT_LENGTH = 256;
    public static final int MAX_SCOPE_TOKENS = 16;

    private static final Pattern SAFE_IDENTIFIER = Pattern.compile("^[A-Za-z0-9][A-Za-z0-9._:-]*$");
    private static final Pattern SAFE_CLIENT_ID = Pattern.compile("^[A-Za-z0-9][A-Za-z0-9._:@/-]*$");
    private static final Pattern SAFE_SCOPE_TOKEN = Pattern.compile("^[A-Za-z0-9:._-]{1,64}$");

    private ConsentScopeInputValidator() {
    }

    public record ValidationFailure(String fieldName, String reasonCode, String message) {
    }

    public static Optional<ValidationFailure> validateConsentId(String rawConsentId) {
        if (rawConsentId == null || rawConsentId.isBlank()) {
            return Optional.of(new ValidationFailure("consentId", "INVALID_CONSENT_ID", "Consent ID is required"));
        }
        if (containsControlChar(rawConsentId)) {
            return Optional.of(new ValidationFailure("consentId", "INVALID_CONSENT_ID", "Consent ID contains illegal control characters"));
        }
        String trimmed = rawConsentId.trim();
        if (trimmed.length() > MAX_CONSENT_ID_LENGTH || trimmed.contains("..") || !SAFE_IDENTIFIER.matcher(trimmed).matches()) {
            return Optional.of(new ValidationFailure("consentId", "INVALID_CONSENT_ID", "Consent ID format is invalid"));
        }
        return Optional.empty();
    }

    public static Optional<ValidationFailure> validateAccountId(String rawAccountId) {
        if (rawAccountId == null || rawAccountId.isBlank()) {
            return Optional.of(new ValidationFailure("accountId", "INVALID_ACCOUNT_ID", "Account ID is required"));
        }
        if (containsControlChar(rawAccountId)) {
            return Optional.of(new ValidationFailure("accountId", "INVALID_ACCOUNT_ID", "Account ID contains illegal control characters"));
        }
        String trimmed = rawAccountId.trim();
        if (trimmed.length() > MAX_ACCOUNT_ID_LENGTH || trimmed.contains("..") || !SAFE_IDENTIFIER.matcher(trimmed).matches()) {
            return Optional.of(new ValidationFailure("accountId", "INVALID_ACCOUNT_ID", "Account ID format is invalid"));
        }
        return Optional.empty();
    }

    public static Optional<ValidationFailure> validateInteractionId(String rawInteractionId) {
        if (rawInteractionId == null || rawInteractionId.isBlank()) {
            return Optional.empty();
        }
        if (containsControlChar(rawInteractionId)) {
            return Optional.of(new ValidationFailure("X-FAPI-Interaction-ID", "INVALID_INTERACTION_ID",
                    "X-FAPI-Interaction-ID contains illegal control characters"));
        }
        String trimmed = rawInteractionId.trim();
        if (trimmed.length() > MAX_INTERACTION_ID_LENGTH || trimmed.contains("..") || !SAFE_IDENTIFIER.matcher(trimmed).matches()) {
            return Optional.of(new ValidationFailure("X-FAPI-Interaction-ID", "INVALID_INTERACTION_ID",
                    "X-FAPI-Interaction-ID format is invalid"));
        }
        return Optional.empty();
    }

    public static Optional<ValidationFailure> validateClientId(String rawClientId) {
        if (rawClientId == null || rawClientId.isBlank()) {
            return Optional.of(new ValidationFailure("clientId", "INVALID_CLIENT_ID", "Authenticated token client_id is required"));
        }
        if (containsControlChar(rawClientId)) {
            return Optional.of(new ValidationFailure("clientId", "INVALID_CLIENT_ID", "Client ID contains illegal control characters"));
        }
        String trimmed = rawClientId.trim();
        if (trimmed.length() > MAX_CLIENT_ID_LENGTH || trimmed.contains("..") || !SAFE_CLIENT_ID.matcher(trimmed).matches()) {
            return Optional.of(new ValidationFailure("clientId", "INVALID_CLIENT_ID", "Client ID format is invalid"));
        }
        return Optional.empty();
    }

    public static Optional<ValidationFailure> validateRequestedScope(String rawScope) {
        if (rawScope == null || rawScope.isBlank()) {
            return Optional.of(new ValidationFailure("requestedScope", "INVALID_SCOPE_SYNTAX", "Requested scope is required"));
        }
        if (containsControlChar(rawScope)) {
            return Optional.of(new ValidationFailure("requestedScope", "INVALID_SCOPE_SYNTAX",
                    "Requested scope contains illegal control characters"));
        }
        String trimmed = rawScope.trim();
        if (trimmed.length() > MAX_SCOPE_TEXT_LENGTH) {
            return Optional.of(new ValidationFailure("requestedScope", "SCOPE_PAYLOAD_TOO_LARGE",
                    "Requested scope exceeds maximum length of " + MAX_SCOPE_TEXT_LENGTH));
        }
        if (trimmed.startsWith(",") || trimmed.endsWith(",") || trimmed.contains(",,")) {
            return Optional.of(new ValidationFailure("requestedScope", "INVALID_SCOPE_SYNTAX",
                    "Requested scope contains malformed comma delimiter"));
        }
        String[] tokens = trimmed.split("[,\\s]+");
        if (tokens.length > MAX_SCOPE_TOKENS) {
            return Optional.of(new ValidationFailure("requestedScope", "SCOPE_PAYLOAD_TOO_LARGE",
                    "Requested scope exceeds maximum token count of " + MAX_SCOPE_TOKENS));
        }
        Set<String> seen = new HashSet<>();
        for (String token : tokens) {
            if (!SAFE_SCOPE_TOKEN.matcher(token).matches()) {
                return Optional.of(new ValidationFailure("requestedScope", "INVALID_SCOPE_SYNTAX",
                        "Requested scope contains invalid token syntax"));
            }
            String normalized = token.toLowerCase(Locale.ROOT);
            if (!seen.add(normalized)) {
                return Optional.of(new ValidationFailure("requestedScope", "DUPLICATE_SCOPE_TOKEN",
                        "Duplicate scope token detected: " + normalized));
            }
        }
        return Optional.empty();
    }

    public static String sanitizeForAudit(String raw) {
        if (raw == null) {
            return null;
        }
        StringBuilder cleaned = new StringBuilder(Math.min(raw.length(), MAX_CONSENT_ID_LENGTH));
        for (int i = 0; i < raw.length() && cleaned.length() < MAX_CONSENT_ID_LENGTH; i++) {
            char ch = raw.charAt(i);
            if (ch >= 0x20 && ch != 0x7F) {
                cleaned.append(ch);
            }
        }
        return cleaned.toString().trim();
    }

    private static boolean containsControlChar(String value) {
        for (int i = 0; i < value.length(); i++) {
            char ch = value.charAt(i);
            if (ch < 0x20 || ch == 0x7F) {
                return true;
            }
        }
        return false;
    }
}
