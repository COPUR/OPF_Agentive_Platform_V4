package com.xbank.opf.cognitive.domain.model;

import java.util.Optional;

/**
 * Canonical OPF V4 caller identity families enforced across regulated API boundaries.
 */
public enum IdentityFamily {
    TPP,
    LFI,
    CUSTOMER,
    INTERNAL_OPERATOR,
    AGENT_FTE;

    public static Optional<IdentityFamily> parse(String raw) {
        if (raw == null || raw.isBlank()) {
            return Optional.empty();
        }
        String normalized = raw.trim()
                .toUpperCase()
                .replaceAll("[^A-Z0-9]+", "_")
                .replaceAll("^_+|_+$", "");
        for (IdentityFamily family : values()) {
            if (family.name().equals(normalized)) {
                return Optional.of(family);
            }
        }
        return Optional.empty();
    }
}
