package com.xbank.opf.cognitive.domain.model;

import java.util.Objects;

/**
 * Verified caller identity propagated from the gateway/JWT boundary into cognitive workflows.
 */
public record CallerIdentity(
        String principal,
        IdentityFamily family,
        String audience
) {
    public CallerIdentity {
        if (principal == null || principal.isBlank()) {
            throw new IllegalArgumentException("principal is required");
        }
        Objects.requireNonNull(family, "family is required");
    }
}
