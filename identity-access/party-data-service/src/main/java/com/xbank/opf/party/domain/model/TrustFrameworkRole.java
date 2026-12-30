package com.xbank.opf.party.domain.model;

import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Set;

/**
 * OPF-27 (OF-04): Al Tareq Trust Framework participant roles and their bound OAuth 2.1 / FAPI 2.0 scopes.
 */
public enum TrustFrameworkRole {
    BDSP(Set.of("accounts:read", "balances:read", "transactions:read", "party:read")),
    BSIP(Set.of("payments:write", "vrp:write", "bulk:write", "fx:write")),
    INSURANCE(Set.of("insurance:read", "insurance:quotes.write"));

    private final Set<String> allowedScopes;

    TrustFrameworkRole(Set<String> allowedScopes) {
        this.allowedScopes = allowedScopes;
    }

    public Set<String> allowedScopes() {
        return allowedScopes;
    }

    public boolean allowsScope(String scope) {
        return scope != null && allowedScopes.contains(scope.trim());
    }

    public static TrustFrameworkRole parse(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new TrustFrameworkValidationException("Trust Framework role is required");
        }
        String normalized = raw.trim().toUpperCase(Locale.ROOT);
        try {
            return TrustFrameworkRole.valueOf(normalized);
        } catch (IllegalArgumentException ex) {
            throw new TrustFrameworkValidationException("Unsupported Trust Framework role: " + raw);
        }
    }

    public static Set<TrustFrameworkRole> parseRoles(Collection<String> rawRoles) {
        if (rawRoles == null || rawRoles.isEmpty()) {
            throw new TrustFrameworkValidationException("At least one Trust Framework role is required");
        }
        Set<TrustFrameworkRole> result = new LinkedHashSet<>();
        for (String r : rawRoles) {
            result.add(parse(r));
        }
        return Set.copyOf(result);
    }

    public static Set<String> validateRequestedScopesForRoles(
            Collection<String> requestedScopes,
            Set<TrustFrameworkRole> allowedRoles
    ) {
        if (requestedScopes == null || requestedScopes.isEmpty()) {
            throw new TrustFrameworkValidationException("At least one requestedScope is required");
        }
        Set<String> result = new LinkedHashSet<>();
        for (String scope : requestedScopes) {
            if (scope == null || scope.isBlank()) {
                throw new TrustFrameworkValidationException("Scope value must not be blank");
            }
            String trimmed = scope.trim();
            boolean permitted = allowedRoles.stream().anyMatch(role -> role.allowsScope(trimmed));
            if (!permitted) {
                throw new TrustFrameworkRoleViolationException(
                        "Requested scope '" + trimmed + "' is forbidden for roles " + allowedRoles);
            }
            result.add(trimmed);
        }
        return Set.copyOf(result);
    }
}
