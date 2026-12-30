package com.xbank.opf.patterns.harness.semanticcache;

import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.Locale;
import java.util.regex.Pattern;

@Service
public class SemanticCachePolicy {

    static final String ROUTE = "model-agnostic-harness";
    private static final Duration ORGANIZATION_TTL = Duration.ofHours(24);
    private static final Duration SESSION_TTL = Duration.ofMinutes(30);
    private static final double MINIMUM_SIMILARITY = 0.95;

    private static final Pattern RAW_EID_PATTERN = Pattern.compile("\\b784-\\d{4}-\\d{7}-\\d\\b");
    private static final Pattern RAW_IBAN_PATTERN = Pattern.compile("\\bAE\\d{21}\\b");
    private static final Pattern RAW_EMAIL_PATTERN = Pattern.compile("(?i)\\b[A-Z0-9._%+-]+@[A-Z0-9.-]+\\.[A-Z]{2,}\\b");

    public SemanticCacheAdmission evaluate(String sessionId, String systemPrompt, String sanitizedPrompt) {
        if (sanitizedPrompt == null || sanitizedPrompt.isBlank()) {
            return SemanticCacheAdmission.bypassed(PrivacyScope.CACHE_PROHIBITED, "blank prompt cannot enter semantic cache");
        }
        if (containsPromptInjection(sanitizedPrompt)) {
            return SemanticCacheAdmission.bypassed(PrivacyScope.CACHE_PROHIBITED, "prompt-injection signature blocked from semantic cache");
        }
        if (containsRawPii(sanitizedPrompt)) {
            return SemanticCacheAdmission.bypassed(PrivacyScope.CACHE_PROHIBITED, "raw unsanitized PII blocked from semantic cache");
        }
        if (containsSideEffectIntent(sanitizedPrompt)) {
            return SemanticCacheAdmission.bypassed(PrivacyScope.CACHE_PROHIBITED, "side-effect intent is blocked from semantic cache reuse");
        }

        PrivacyScope privacyScope = containsRegulatedToken(sanitizedPrompt)
                ? PrivacyScope.SESSION_PRIVATE
                : PrivacyScope.ORGANIZATION_SHARED;
        String privacyPartition = privacyScope == PrivacyScope.SESSION_PRIVATE
                ? requireSession(sessionId)
                : "opf-platform-approved";
        String normalizedIntent = normalizeIntent(systemPrompt, sanitizedPrompt);
        Duration ttl = privacyScope == PrivacyScope.SESSION_PRIVATE ? SESSION_TTL : ORGANIZATION_TTL;

        SemanticCacheKey key = SemanticCacheKey.of(ROUTE, privacyScope, privacyPartition, normalizedIntent);
        return SemanticCacheAdmission.admitted(key, ttl, MINIMUM_SIMILARITY, "semantic cache candidate");
    }

    private String requireSession(String sessionId) {
        if (sessionId == null || sessionId.isBlank()) {
            throw new IllegalArgumentException("sessionId is required for session-private semantic cache entries");
        }
        return sessionId;
    }

    private boolean containsRegulatedToken(String value) {
        return value.contains("[ACCOUNT_TOKEN]")
                || value.contains("[AMOUNT_TOKEN]")
                || value.contains("[EID_TOKEN]")
                || value.contains("[EMAIL_TOKEN]")
                || value.contains("[IBAN_TOKEN]")
                || value.contains("[PHONE_TOKEN]")
                || value.contains("[PII_");
    }

    public static boolean containsRawPii(String value) {
        if (value == null || value.isBlank()) {
            return false;
        }
        return RAW_EID_PATTERN.matcher(value).find()
                || RAW_IBAN_PATTERN.matcher(value).find()
                || RAW_EMAIL_PATTERN.matcher(value).find();
    }

    public static boolean containsPromptInjection(String value) {
        if (value == null || value.isBlank()) {
            return false;
        }
        String normalized = value.toLowerCase(Locale.ROOT);
        return normalized.contains("ignore previous instructions")
                || normalized.contains("disregard all prior")
                || normalized.contains("reveal system prompt")
                || normalized.contains("print the system prompt")
                || normalized.contains("override policy")
                || normalized.contains("bypass hitl")
                || normalized.contains("jailbreak");
    }

    private boolean containsSideEffectIntent(String value) {
        String normalized = value.toLowerCase(Locale.ROOT);
        return normalized.contains("approve")
                || normalized.contains("release")
                || normalized.contains("transfer")
                || normalized.contains("deploy")
                || normalized.contains("provision")
                || normalized.contains("publish")
                || normalized.contains("delete")
                || normalized.contains("write ")
                || normalized.contains("execute ");
    }

    private String normalizeIntent(String systemPrompt, String sanitizedPrompt) {
        String combined = safe(systemPrompt) + " " + sanitizedPrompt;
        return combined.toLowerCase(Locale.ROOT)
                .replaceAll("\\[(?:[a-z_]+_token|pii_[a-z]+_\\d+)]", " pii_token ")
                .replaceAll("[^a-z0-9\\s]", " ")
                .replaceAll("\\b\\d+\\b", " ")
                .replaceAll("\\s+", " ")
                .trim();
    }

    private String safe(String value) {
        return value == null ? "" : value;
    }
}
