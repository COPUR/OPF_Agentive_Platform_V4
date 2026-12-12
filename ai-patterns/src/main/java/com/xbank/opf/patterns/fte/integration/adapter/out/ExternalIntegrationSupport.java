package com.xbank.opf.patterns.fte.integration.adapter.out;

import com.xbank.opf.patterns.fte.identity.domain.AgentIdentityProfile;
import com.xbank.opf.patterns.harness.StructuredOpenFinanceSanitizer;
import org.springframework.web.reactive.function.client.WebClient;

import java.util.Objects;

final class ExternalIntegrationSupport {

    private static final StructuredOpenFinanceSanitizer SANITIZER = new StructuredOpenFinanceSanitizer();

    private ExternalIntegrationSupport() {
    }

    static void requireRole(AgentIdentityProfile agentIdentity, String requiredRole) {
        Objects.requireNonNull(agentIdentity, "AgentIdentityProfile is required");
        if (!agentIdentity.hasRole(requiredRole)) {
            throw new SecurityException("Agent " + agentIdentity.getEmployeeId() + " lacks " + requiredRole);
        }
    }

    static String sanitize(String raw) {
        return raw == null ? "" : SANITIZER.sanitize(raw);
    }

    static String requireNonBlank(String value, String fieldName) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(fieldName + " is required");
        }
        return value.trim();
    }

    static String postJson(WebClient webClient, String path, String bearerToken, Object payload, String failurePrefix) {
        if (bearerToken == null || bearerToken.isBlank()) {
            throw new IllegalStateException(failurePrefix + ": integration bearer token is missing in live mode");
        }
        try {
            return webClient.post()
                    .uri(path)
                    .header("Authorization", "Bearer " + bearerToken)
                    .header("Content-Type", "application/json")
                    .bodyValue(payload)
                    .retrieve()
                    .bodyToMono(String.class)
                    .block();
        } catch (Exception ex) {
            throw new IllegalStateException(failurePrefix + ": " + ex.getMessage(), ex);
        }
    }
}
