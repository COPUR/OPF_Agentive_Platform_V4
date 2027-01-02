package com.xbank.opf.party.domain.model;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Pure, stateless, O(n) single-pass domain input validator for Open Finance consent scope
 * enforcement requests, headers, identifiers, CAS versions, and preflight payloads (OPF-154).
 *
 * <p>Uses linear character-class checks without backtracking regular expressions and performs
 * zero filesystem, network, or repository I/O.
 */
public final class ConsentInputValidator {

    private static final int MAX_TRACEPARENT_RAW_LENGTH = 128;
    private static final Set<String> SUPPORTED_OPERATIONS = Set.of(
            "ENFORCE_SCOPE",
            "ENFORCE_BALANCES",
            "REVOKE_CONSENT"
    );

    private final ConsentInputValidationPolicy policy;

    public ConsentInputValidator(ConsentInputValidationPolicy policy) {
        this.policy = Objects.requireNonNull(policy, "policy is required");
    }

    public ConsentInputValidationPolicy policy() {
        return policy;
    }

    public record ScopeValidationResult(ConsentScope parsedScope, ConsentInputViolation violation) {
        public boolean isValid() {
            return parsedScope != null && violation == null;
        }
    }

    public Optional<ConsentInputViolation> validateConsentId(String rawConsentId, boolean blankAsInvalidScope) {
        if (rawConsentId == null || rawConsentId.isBlank()) {
            String code = blankAsInvalidScope ? "INVALID_SCOPE_REQUEST" : "INVALID_CONSENT_ID";
            return Optional.of(new ConsentInputViolation("consentId", code, "Consent ID is required"));
        }
        if (containsControlChar(rawConsentId)) {
            return Optional.of(new ConsentInputViolation(
                    "consentId", "INVALID_CONSENT_ID", "Consent ID must not contain control characters"));
        }
        String trimmed = rawConsentId.trim();
        if (trimmed.length() > policy.maxConsentIdLength()) {
            return Optional.of(new ConsentInputViolation(
                    "consentId",
                    "INVALID_CONSENT_ID",
                    "Consent ID exceeds max length of " + policy.maxConsentIdLength()));
        }
        if (!isSafeIdentifier(trimmed)) {
            return Optional.of(new ConsentInputViolation(
                    "consentId",
                    "INVALID_CONSENT_ID",
                    "Consent ID contains invalid characters or path traversal sequence"));
        }
        return Optional.empty();
    }

    public Optional<ConsentInputViolation> validateAccountId(String rawAccountId, boolean blankAsInvalidScope) {
        if (rawAccountId == null || rawAccountId.isBlank()) {
            String code = blankAsInvalidScope ? "INVALID_SCOPE_REQUEST" : "INVALID_ACCOUNT_ID";
            return Optional.of(new ConsentInputViolation("accountId", code, "Account ID is required"));
        }
        if (containsControlChar(rawAccountId)) {
            return Optional.of(new ConsentInputViolation(
                    "accountId", "INVALID_ACCOUNT_ID", "Account ID must not contain control characters"));
        }
        String trimmed = rawAccountId.trim();
        if (trimmed.length() > policy.maxAccountIdLength()) {
            return Optional.of(new ConsentInputViolation(
                    "accountId",
                    "INVALID_ACCOUNT_ID",
                    "Account ID exceeds max length of " + policy.maxAccountIdLength()));
        }
        if (!isSafeIdentifier(trimmed)) {
            return Optional.of(new ConsentInputViolation(
                    "accountId",
                    "INVALID_ACCOUNT_ID",
                    "Account ID contains invalid characters or path traversal sequence"));
        }
        return Optional.empty();
    }

    public ScopeValidationResult validateRequestedScope(String rawScope) {
        if (rawScope == null || rawScope.isBlank()) {
            return new ScopeValidationResult(
                    null, new ConsentInputViolation("requestedScope", "INVALID_SCOPE_REQUEST", "Requested scope is required"));
        }
        if (containsControlChar(rawScope)) {
            return new ScopeValidationResult(
                    null,
                    new ConsentInputViolation(
                            "requestedScope", "INVALID_SCOPE_REQUEST", "Requested scope must not contain control characters"));
        }
        String trimmed = rawScope.trim();
        if (trimmed.length() > policy.maxScopeLength()) {
            return new ScopeValidationResult(
                    null,
                    new ConsentInputViolation(
                            "requestedScope",
                            "INVALID_SCOPE_REQUEST",
                            "Requested scope exceeds max length of " + policy.maxScopeLength()));
        }
        for (int i = 0; i < trimmed.length(); i++) {
            char c = trimmed.charAt(i);
            if (!isSafeScopeChar(c)) {
                return new ScopeValidationResult(
                        null,
                        new ConsentInputViolation(
                                "requestedScope",
                                "INVALID_SCOPE_REQUEST",
                                "Requested scope contains disallowed characters"));
            }
        }
        if (hasEmptyCommaSegment(trimmed)) {
            return new ScopeValidationResult(
                    null,
                    new ConsentInputViolation(
                            "requestedScope",
                            "INVALID_SCOPE_REQUEST",
                            "Requested scope contains an empty comma-delimited segment"));
        }

        List<String> tokens = tokenizeScopes(trimmed);
        if (tokens.isEmpty()) {
            return new ScopeValidationResult(
                    null, new ConsentInputViolation("requestedScope", "INVALID_SCOPE_REQUEST", "Requested scope is required"));
        }
        if (tokens.size() > policy.maxScopeTokens()) {
            return new ScopeValidationResult(
                    null,
                    new ConsentInputViolation(
                            "requestedScope",
                            "INVALID_SCOPE_REQUEST",
                            "Requested scope exceeds max token limit of " + policy.maxScopeTokens()));
        }

        Set<String> seen = new LinkedHashSet<>();
        for (String token : tokens) {
            String normalized = token.toLowerCase(Locale.ROOT);
            if (!seen.add(normalized) && policy.rejectDuplicateScopes()) {
                return new ScopeValidationResult(
                        null,
                        new ConsentInputViolation(
                                "requestedScope",
                                "INVALID_SCOPE_REQUEST",
                                "Duplicate scope token is not allowed: " + normalized));
            }
        }

        try {
            ConsentScope parsed = new ConsentScope(seen);
            return new ScopeValidationResult(parsed, null);
        } catch (InvalidConsentScopeException ex) {
            return new ScopeValidationResult(
                    null, new ConsentInputViolation("requestedScope", "INVALID_SCOPE_REQUEST", ex.getMessage()));
        }
    }

    public Optional<ConsentInputViolation> validateInteractionId(String rawInteractionId) {
        if (rawInteractionId == null || rawInteractionId.isBlank()) {
            return Optional.empty();
        }
        if (containsControlChar(rawInteractionId)) {
            return Optional.of(new ConsentInputViolation(
                    "interactionId", "INVALID_INTERACTION_ID", "X-FAPI-Interaction-ID must not contain control characters"));
        }
        String trimmed = rawInteractionId.trim();
        if (trimmed.length() > policy.maxInteractionIdLength()) {
            return Optional.of(new ConsentInputViolation(
                    "interactionId",
                    "INVALID_INTERACTION_ID",
                    "X-FAPI-Interaction-ID exceeds max length of " + policy.maxInteractionIdLength()));
        }
        if (looksLikeCredentialMaterial(trimmed)) {
            return Optional.of(new ConsentInputViolation(
                    "interactionId",
                    "INVALID_INTERACTION_ID",
                    "X-FAPI-Interaction-ID must not contain credential or secret material"));
        }
        if (!isSafeIdentifier(trimmed)) {
            return Optional.of(new ConsentInputViolation(
                    "interactionId",
                    "INVALID_INTERACTION_ID",
                    "X-FAPI-Interaction-ID must use safe ASCII characters [A-Za-z0-9._:-] without path traversal"));
        }
        return Optional.empty();
    }

    public Optional<ConsentInputViolation> validateExpectedVersion(Long expectedVersion) {
        if (expectedVersion != null && expectedVersion < 0L) {
            return Optional.of(new ConsentInputViolation(
                    "expectedVersion", "INVALID_EXPECTED_VERSION", "Expected consent version must be non-negative"));
        }
        return Optional.empty();
    }

    public Optional<ConsentInputViolation> validateIdempotencyKey(String rawIdempotencyKey) {
        if (rawIdempotencyKey == null) {
            return Optional.empty();
        }
        if (rawIdempotencyKey.isEmpty()
                || containsControlChar(rawIdempotencyKey)
                || rawIdempotencyKey.length() > policy.maxIdempotencyKeyLength()
                || !ConsentScopeIdempotencyRecord.isValidKey(rawIdempotencyKey)) {
            return Optional.of(new ConsentInputViolation(
                    "idempotencyKey",
                    "INVALID_IDEMPOTENCY_KEY",
                    "Idempotency-Key must be 1.." + policy.maxIdempotencyKeyLength()
                            + " safe ASCII characters [A-Za-z0-9._:-]"));
        }
        return Optional.empty();
    }

    public Optional<ConsentInputViolation> validateTraceparent(String rawTraceparent) {
        if (rawTraceparent == null || rawTraceparent.isBlank()) {
            return Optional.empty();
        }
        if (containsControlChar(rawTraceparent) || rawTraceparent.length() > MAX_TRACEPARENT_RAW_LENGTH) {
            return Optional.of(new ConsentInputViolation(
                    "traceparent",
                    "INVALID_TRACEPARENT",
                    "traceparent header must not contain control characters or exceed " + MAX_TRACEPARENT_RAW_LENGTH + " chars"));
        }
        if (policy.strictTraceparent() && !ConsentScopeTelemetryEvent.isValidTraceparent(rawTraceparent)) {
            return Optional.of(new ConsentInputViolation(
                    "traceparent",
                    "INVALID_TRACEPARENT",
                    "traceparent header must conform to W3C Trace Context format (00-<32hex>-<16hex>-<2hex>)"));
        }
        return Optional.empty();
    }

    public String normalizeOperation(String rawOperation) {
        if (rawOperation == null || rawOperation.isBlank()) {
            return "ENFORCE_SCOPE";
        }
        return rawOperation.trim().toUpperCase(Locale.ROOT);
    }

    public List<ConsentInputViolation> validatePreflight(
            String rawOperation,
            String consentId,
            String requestedScope,
            String accountId,
            Long expectedVersion,
            String interactionId,
            String traceparent,
            String idempotencyKey
    ) {
        List<ConsentInputViolation> violations = new ArrayList<>();
        String op = normalizeOperation(rawOperation);
        if (!SUPPORTED_OPERATIONS.contains(op)) {
            violations.add(new ConsentInputViolation(
                    "operation",
                    "INVALID_OPERATION",
                    "Operation must be one of ENFORCE_SCOPE, ENFORCE_BALANCES, REVOKE_CONSENT"));
        }
        validateConsentId(consentId, false).ifPresent(violations::add);
        if ("ENFORCE_SCOPE".equals(op)) {
            ScopeValidationResult scopeResult = validateRequestedScope(requestedScope);
            if (!scopeResult.isValid()) {
                violations.add(scopeResult.violation());
            }
        } else if ("ENFORCE_BALANCES".equals(op)) {
            validateAccountId(accountId, false).ifPresent(violations::add);
        }
        validateExpectedVersion(expectedVersion).ifPresent(violations::add);
        validateInteractionId(interactionId).ifPresent(violations::add);
        validateTraceparent(traceparent).ifPresent(violations::add);
        validateIdempotencyKey(idempotencyKey).ifPresent(violations::add);
        return List.copyOf(violations);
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
        return ConsentScopeTelemetryEvent.redactSensitive(raw);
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

    private static boolean isSafeScopeChar(char c) {
        return (c >= 'A' && c <= 'Z')
                || (c >= 'a' && c <= 'z')
                || (c >= '0' && c <= '9')
                || c == '_'
                || c == ':'
                || c == '-'
                || c == ','
                || c == ' ';
    }

    private static boolean looksLikeCredentialMaterial(String trimmed) {
        String lower = trimmed.toLowerCase(Locale.ROOT);
        return lower.startsWith("bearer ")
                || lower.startsWith("dpop ")
                || trimmed.startsWith("eyJ")
                || lower.contains("token=")
                || lower.contains("secret=");
    }

    private static boolean hasEmptyCommaSegment(String trimmed) {
        if (trimmed.startsWith(",") || trimmed.endsWith(",")) {
            return true;
        }
        boolean expectingTokenAfterComma = false;
        for (int i = 0; i < trimmed.length(); i++) {
            char c = trimmed.charAt(i);
            if (c == ',') {
                if (expectingTokenAfterComma) {
                    return true;
                }
                expectingTokenAfterComma = true;
            } else if (c != ' ') {
                expectingTokenAfterComma = false;
            }
        }
        return expectingTokenAfterComma;
    }

    private static List<String> tokenizeScopes(String trimmed) {
        List<String> tokens = new ArrayList<>();
        int start = -1;
        for (int i = 0; i < trimmed.length(); i++) {
            char c = trimmed.charAt(i);
            if (c == ' ' || c == ',') {
                if (start >= 0) {
                    tokens.add(trimmed.substring(start, i));
                    start = -1;
                }
            } else if (start < 0) {
                start = i;
            }
        }
        if (start >= 0) {
            tokens.add(trimmed.substring(start));
        }
        return tokens;
    }
}
