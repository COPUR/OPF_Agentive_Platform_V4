package com.xbank.opf.party.domain.model;

import java.util.Arrays;
import java.util.Collections;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;

public record ConsentScope(Set<String> values) {
    public static final Set<String> DEFAULT_SCOPES = Set.of("accounts", "balances", "transactions");
    public static final Set<String> ALLOWED_SCOPES = Set.of(
            "accounts",
            "balances",
            "transactions",
            "party",
            "beneficiaries",
            "payments",
            "insurance",
            "fx",
            "webhooks"
    );

    public ConsentScope {
        if (values == null || values.isEmpty()) {
            throw new InvalidConsentScopeException("At least one consent scope is required");
        }
        TreeSet<String> normalized = values.stream()
                .map(ConsentScope::normalize)
                .collect(Collectors.toCollection(TreeSet::new));
        Set<String> unknownScopes = normalized.stream()
                .filter(scope -> !ALLOWED_SCOPES.contains(scope))
                .collect(Collectors.toCollection(TreeSet::new));
        if (!unknownScopes.isEmpty()) {
            throw new InvalidConsentScopeException("Unsupported consent scope: " + String.join(" ", unknownScopes));
        }
        values = Collections.unmodifiableSet(normalized);
    }

    public static ConsentScope parseOrDefault(String scopeText) {
        if (scopeText == null || scopeText.isBlank()) {
            return new ConsentScope(DEFAULT_SCOPES);
        }
        return parseRequired(scopeText);
    }

    public static ConsentScope parseRequired(String scopeText) {
        if (scopeText == null || scopeText.isBlank()) {
            throw new InvalidConsentScopeException("At least one consent scope is required");
        }
        Set<String> scopes = Arrays.stream(scopeText.trim().split("[,\\s]+"))
                .map(ConsentScope::normalize)
                .collect(Collectors.toCollection(TreeSet::new));
        return new ConsentScope(scopes);
    }

    public boolean includes(ConsentScope requestedScope) {
        return values.containsAll(requestedScope.values());
    }

    public String asOAuthScope() {
        return String.join(" ", values);
    }

    private static String normalize(String scope) {
        if (scope == null || scope.isBlank()) {
            throw new InvalidConsentScopeException("Consent scopes cannot be blank");
        }
        return scope.trim().toLowerCase();
    }
}
