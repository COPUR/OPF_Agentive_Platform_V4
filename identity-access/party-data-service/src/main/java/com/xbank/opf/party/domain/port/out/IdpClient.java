package com.xbank.opf.party.domain.port.out;

import java.time.Instant;

public record IdpClient(String provider, String clientId, String clientSecret, Instant issuedAt) {
    public IdpClient {
        if (provider == null || provider.isBlank()) {
            throw new IllegalArgumentException("IdP provider is required");
        }
        if (clientId == null || clientId.isBlank()) {
            throw new IllegalArgumentException("IdP client id is required");
        }
        if (clientSecret == null || clientSecret.isBlank()) {
            throw new IllegalArgumentException("IdP client secret is required");
        }
        if (issuedAt == null) {
            throw new IllegalArgumentException("IdP credential issue time is required");
        }
        provider = provider.trim();
        clientId = clientId.trim();
    }
}
