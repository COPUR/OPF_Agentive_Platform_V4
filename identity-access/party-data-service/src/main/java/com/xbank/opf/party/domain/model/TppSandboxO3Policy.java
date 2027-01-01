package com.xbank.opf.party.domain.model;

import java.math.BigInteger;
import java.net.URI;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;

/**
 * Immutable domain policy governing OPF's local TPP sandbox O3 cryptographic functions (OPF-142).
 */
public record TppSandboxO3Policy(
        boolean enabled,
        TppO3ExecutionMode executionMode,
        boolean rejectHostedO3Utils,
        String defaultIssuer,
        Set<String> supportedSpecReleases,
        int maxJwtTtlSeconds,
        int maxItems
) {

    private static final BigInteger NINETY_SEVEN = BigInteger.valueOf(97);

    public TppSandboxO3Policy {
        Objects.requireNonNull(executionMode, "executionMode must not be null");
        defaultIssuer = defaultIssuer == null ? "" : defaultIssuer.trim();
        supportedSpecReleases = supportedSpecReleases == null ? Set.of() : Set.copyOf(supportedSpecReleases);
        if (maxJwtTtlSeconds < 30 || maxJwtTtlSeconds > 300) {
            throw new IllegalArgumentException("maxJwtTtlSeconds must be between 30 and 300");
        }
        if (maxItems < 1 || maxItems > 500) {
            throw new IllegalArgumentException("maxItems must be between 1 and 500");
        }
    }

    public static boolean isHttpsUri(String value) {
        if (value == null || value.isBlank()) {
            return false;
        }
        try {
            URI uri = URI.create(value.trim());
            return "https".equalsIgnoreCase(uri.getScheme())
                    && uri.getHost() != null
                    && !uri.getHost().isBlank();
        } catch (IllegalArgumentException ex) {
            return false;
        }
    }

    public static String normalizeIban(String rawIban) {
        return rawIban == null ? "" : rawIban.replaceAll("\\s+", "").toUpperCase(Locale.ROOT);
    }

    public static boolean isValidUaeIban(String rawIban) {
        String iban = normalizeIban(rawIban);
        if (iban.length() != 23 || !iban.startsWith("AE")) {
            return false;
        }
        for (int i = 2; i < iban.length(); i++) {
            if (!Character.isDigit(iban.charAt(i))) {
                return false;
            }
        }
        String rearranged = iban.substring(4) + iban.substring(0, 4);
        StringBuilder numeric = new StringBuilder(rearranged.length() + 4);
        for (int i = 0; i < rearranged.length(); i++) {
            char c = rearranged.charAt(i);
            if (c >= 'A' && c <= 'Z') {
                numeric.append(c - 'A' + 10);
            } else {
                numeric.append(c);
            }
        }
        return new BigInteger(numeric.toString()).mod(NINETY_SEVEN).intValue() == 1;
    }

    public static boolean isDeprecatedHostedO3Reference(String value) {
        if (value == null || value.isBlank()) {
            return false;
        }
        String lower = value.toLowerCase(Locale.ROOT);
        return lower.contains("/o3/v1")
                || lower.contains("message-signature")
                || lower.contains("message-encryption")
                || lower.contains("o3-utils")
                || lower.contains("o3util");
    }
}
