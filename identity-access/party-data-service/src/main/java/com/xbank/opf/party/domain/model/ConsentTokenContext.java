package com.xbank.opf.party.domain.model;

import java.time.Instant;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * Pure domain representation of verified OAuth2/FAPI2 token claims used for fail-closed consent enforcement.
 */
public record ConsentTokenContext(
        boolean authenticated,
        String clientId,
        Set<String> tokenScopes,
        String boundConsentId,
        Instant expiresAt,
        boolean clientBound
) {
    public ConsentTokenContext {
        tokenScopes = tokenScopes == null
                ? Set.of()
                : Collections.unmodifiableSet(new LinkedHashSet<>(tokenScopes));
    }

    public static ConsentTokenContext unauthenticated() {
        return new ConsentTokenContext(false, null, Set.of(), null, null, false);
    }

    public static ConsentTokenContext authenticated(
            String clientId,
            Set<String> tokenScopes,
            String boundConsentId,
            Instant expiresAt,
            boolean clientBound
    ) {
        return new ConsentTokenContext(true, clientId, tokenScopes, boundConsentId, expiresAt, clientBound);
    }

    public boolean hasValidClientIdentity() {
        return authenticated && clientId != null && !clientId.isBlank();
    }

    public boolean isUnexpiredAt(Instant now) {
        return expiresAt != null && expiresAt.isAfter(now);
    }

    public boolean hasScopeFor(ConsentScope requestedScope) {
        if (tokenScopes.isEmpty()) {
            return false;
        }
        Set<String> normalizedTokenScopes = new LinkedHashSet<>();
        for (String raw : tokenScopes) {
            if (raw != null && !raw.isBlank()) {
                normalizedTokenScopes.add(raw.trim().toLowerCase());
            }
        }
        for (String req : requestedScope.values()) {
            boolean directMatch = normalizedTokenScopes.contains(req)
                    || normalizedTokenScopes.contains("openfinance:" + req);
            boolean aispReadMatch = ("accounts".equals(req) || "balances".equals(req) || "transactions".equals(req))
                    && normalizedTokenScopes.contains("openfinance:accounts.read");
            if (!directMatch && !aispReadMatch) {
                return false;
            }
        }
        return true;
    }
}
