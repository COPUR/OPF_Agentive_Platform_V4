package com.xbank.opf.patterns.harness;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Controlled vault mapping sensitive Open Finance PII values to deterministic,
 * irreversible-without-vault tokens (e.g., {@code [PII_IBAN_1]}, {@code [PII_EID_1]}).
 * <p>
 * Prompt contexts only ever receive the opaque tokens. Downstream reconstruction
 * is explicitly gated and fails closed unless authorized outside prompt execution.
 */
public class PiiTokenVault {

    public enum PiiCategory {
        EID,
        IBAN,
        ACCOUNT,
        EMAIL,
        PHONE,
        AMOUNT
    }

    private static final Pattern TOKEN_PATTERN = Pattern.compile("\\[PII_([A-Z]+)_(\\d+)]");

    private final Map<String, String> valueKeyToToken = new ConcurrentHashMap<>();
    private final Map<String, String> tokenToRawValue = new ConcurrentHashMap<>();
    private final Map<String, PiiCategory> tokenToCategory = new ConcurrentHashMap<>();
    private final Map<PiiCategory, AtomicInteger> categoryCounters = new ConcurrentHashMap<>();

    public String tokenize(PiiCategory category, String rawValue) {
        Objects.requireNonNull(category, "PII category is required");
        if (rawValue == null || rawValue.isBlank()) {
            return rawValue;
        }
        String normalizedValue = rawValue.trim();
        String lookupKey = category.name() + "::" + normalizedValue;

        return valueKeyToToken.computeIfAbsent(lookupKey, ignored -> {
            int sequence = categoryCounters
                    .computeIfAbsent(category, ignoredCat -> new AtomicInteger(0))
                    .incrementAndGet();
            String token = "[PII_" + category.name() + "_" + sequence + "]";
            tokenToRawValue.put(token, normalizedValue);
            tokenToCategory.put(token, category);
            return token;
        });
    }

    public Optional<String> resolve(String token) {
        if (token == null || token.isBlank()) {
            return Optional.empty();
        }
        return Optional.ofNullable(tokenToRawValue.get(token.trim()));
    }

    /**
     * Reconstructs tokens into raw PII values strictly outside prompt context when
     * downstream execution has been deterministically approved.
     */
    public String reconstruct(String tokenizedPayload, boolean downstreamApproved) {
        if (!downstreamApproved) {
            throw new SecurityException("Downstream PII reconstruction is denied without explicit approval");
        }
        if (tokenizedPayload == null || tokenizedPayload.isBlank()) {
            return tokenizedPayload;
        }
        Matcher matcher = TOKEN_PATTERN.matcher(tokenizedPayload);
        StringBuilder reconstructed = new StringBuilder();
        while (matcher.find()) {
            String token = matcher.group(0);
            String rawValue = tokenToRawValue.get(token);
            String replacement = rawValue != null ? rawValue : token;
            matcher.appendReplacement(reconstructed, Matcher.quoteReplacement(replacement));
        }
        matcher.appendTail(reconstructed);
        return reconstructed.toString();
    }

    /**
     * Returns an unmodifiable diagnostic snapshot of issued tokens and categories without exposing raw values.
     */
    public Map<String, PiiCategory> issuedTokenCategories() {
        return Collections.unmodifiableMap(new LinkedHashMap<>(tokenToCategory));
    }

    public int size() {
        return tokenToRawValue.size();
    }
}
