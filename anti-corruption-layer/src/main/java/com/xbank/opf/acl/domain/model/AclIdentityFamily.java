package com.xbank.opf.acl.domain.model;

import java.util.Optional;

/**
 * Canonical OPF V4 identity families recognized by the BaaS Anti-Corruption Layer.
 * Only internal regulated callers (LFI, INTERNAL_OPERATOR, AGENT_FTE) may invoke ACL endpoints.
 */
public enum AclIdentityFamily {
    TPP(false),
    LFI(true),
    CUSTOMER(false),
    INTERNAL_OPERATOR(true),
    AGENT_FTE(true);

    private final boolean permittedForInternalAcl;

    AclIdentityFamily(boolean permittedForInternalAcl) {
        this.permittedForInternalAcl = permittedForInternalAcl;
    }

    public boolean isPermittedForInternalAcl() {
        return permittedForInternalAcl;
    }

    public static Optional<AclIdentityFamily> parse(String raw) {
        if (raw == null || raw.isBlank()) {
            return Optional.empty();
        }
        String normalized = raw.trim()
                .toUpperCase()
                .replaceAll("[^A-Z0-9]+", "_")
                .replaceAll("^_+|_+$", "");
        for (AclIdentityFamily family : values()) {
            if (family.name().equals(normalized)) {
                return Optional.of(family);
            }
        }
        return Optional.empty();
    }
}
