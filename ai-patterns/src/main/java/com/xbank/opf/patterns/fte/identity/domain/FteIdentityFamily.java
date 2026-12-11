package com.xbank.opf.patterns.fte.identity.domain;

import java.util.Optional;

/**
 * Canonical OPF V4 identity families for Agent-FTE control-plane and HITL separation of duties.
 */
public enum FteIdentityFamily {
    TPP,
    LFI,
    CUSTOMER,
    INTERNAL_OPERATOR,
    AGENT_FTE;

    public boolean canInvokeAgentExecution() {
        return this == INTERNAL_OPERATOR || this == AGENT_FTE;
    }

    public boolean canApproveHitlGate() {
        return this == INTERNAL_OPERATOR;
    }

    public static Optional<FteIdentityFamily> parse(String raw) {
        if (raw == null || raw.isBlank()) {
            return Optional.empty();
        }
        String normalized = raw.trim()
                .toUpperCase()
                .replaceAll("[^A-Z0-9]+", "_")
                .replaceAll("^_+|_+$", "");
        for (FteIdentityFamily family : values()) {
            if (family.name().equals(normalized)) {
                return Optional.of(family);
            }
        }
        return Optional.empty();
    }
}
