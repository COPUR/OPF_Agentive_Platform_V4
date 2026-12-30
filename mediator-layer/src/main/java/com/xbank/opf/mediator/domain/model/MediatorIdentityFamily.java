package com.xbank.opf.mediator.domain.model;

import java.util.Optional;

/**
 * Canonical OPF V4 identity families enforced at the Mediator orchestration boundary.
 */
public enum MediatorIdentityFamily {
    TPP,
    LFI,
    CUSTOMER,
    INTERNAL_OPERATOR,
    AGENT_FTE;

    public static Optional<MediatorIdentityFamily> parse(String raw) {
        if (raw == null || raw.isBlank()) {
            return Optional.empty();
        }
        String normalized = raw.trim()
                .toUpperCase()
                .replaceAll("[^A-Z0-9]+", "_")
                .replaceAll("^_+|_+$", "");
        for (MediatorIdentityFamily family : values()) {
            if (family.name().equals(normalized)) {
                return Optional.of(family);
            }
        }
        return Optional.empty();
    }
}
