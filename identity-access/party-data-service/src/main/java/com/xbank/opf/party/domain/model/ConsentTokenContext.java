package com.xbank.opf.party.domain.model;

import java.time.Instant;
import java.util.Locale;
import java.util.Set;

/**
 * Immutable verified OAuth2/FAPI2 token context evaluated fail-closed during Open Finance consent scope enforcement (OPF-134).
 */
public record ConsentTokenContext(
        boolean authenticated,
        String clientId,
        Set<String> scopes,
        String boundConsentId,
        Instant expiresAt,
        boolean clientBound
) {
    public ConsentTokenContext {
        scopes = scopes == null ? Set.of() : Set.copyOf(scopes);
    }

    public static ConsentTokenContext unauthenticated() {
        return new ConsentTokenContext(false, null, Set.of(), null, null, false);
    }

    public static ConsentTokenContext authenticated(
            String clientId,
            Set<String> scopes,
            String boundConsentId,
            Instant expiresAt,
            boolean clientBound
    ) {
        return new ConsentTokenContext(true, clientId, scopes, boundConsentId, expiresAt, clientBound);
    }

    public boolean isExpiredAt(Instant now) {
        return expiresAt == null || !expiresAt.isAfter(now);
    }

    public boolean hasScope(String requestedScope) {
        if (requestedScope == null || requestedScope.isBlank()) {
            return false;
        }
        String target = requestedScope.trim().toLowerCase(Locale.ROOT);
        for (String s : scopes) {
            if (s != null && s.trim().toLowerCase(Locale.ROOT).equals(target)) {
                return true;
            }
        }
        return false;
    }

    public boolean hasAllScopes(Set<String> requiredScopes) {
        if (requiredScopes == null || requiredScopes.isEmpty()) {
            return false;
        }
        for (String scope : requiredScopes) {
            if (!hasScope(scope)) {
                return false;
            }
        }
        return true;
    }
}
