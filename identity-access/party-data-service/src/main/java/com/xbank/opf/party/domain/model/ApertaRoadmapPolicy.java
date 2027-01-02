package com.xbank.opf.party.domain.model;

import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Immutable Project Aperta roadmap governance policy enforcing the fail-closed
 * "no public technical specification -> no runtime implementation" gate (OPF-77).
 */
public record ApertaRoadmapPolicy(
        boolean enabled,
        ApertaSpecificationStatus specificationStatus,
        boolean implementationEnabled,
        String publicSpecificationUri,
        String publicSpecificationSha256,
        Set<String> participatingJurisdictions,
        int maxItems
) {

    private static final Pattern SHA256_HEX_PATTERN = Pattern.compile("^[0-9a-fA-F]{64}$");

    public ApertaRoadmapPolicy {
        Objects.requireNonNull(specificationStatus, "specificationStatus must not be null");
        publicSpecificationUri = publicSpecificationUri == null ? "" : publicSpecificationUri.trim();
        publicSpecificationSha256 = publicSpecificationSha256 == null
                ? ""
                : publicSpecificationSha256.trim().toLowerCase(Locale.ROOT);
        Set<String> normalizedJurisdictions = new LinkedHashSet<>();
        if (participatingJurisdictions != null) {
            for (String jur : participatingJurisdictions) {
                if (jur != null && !jur.isBlank()) {
                    normalizedJurisdictions.add(jur.trim().toUpperCase(Locale.ROOT));
                }
            }
        }
        participatingJurisdictions = Set.copyOf(normalizedJurisdictions);
        if (maxItems < 1 || maxItems > 500) {
            throw new IllegalArgumentException("maxItems must be between 1 and 500");
        }
    }

    public static boolean isHttpsUri(String value) {
        if (value == null) {
            return false;
        }
        String trimmed = value.trim();
        return trimmed.startsWith("https://") && trimmed.length() > "https://a.b".length() && !trimmed.contains(" ");
    }

    public static boolean isValidSha256Hex(String value) {
        return value != null && SHA256_HEX_PATTERN.matcher(value.trim()).matches();
    }

    public boolean hasRatifiedPublicSpecification() {
        return specificationStatus == ApertaSpecificationStatus.RATIFIED_PUBLIC_TECHNICAL_SPEC
                && isHttpsUri(publicSpecificationUri)
                && isValidSha256Hex(publicSpecificationSha256);
    }
}
