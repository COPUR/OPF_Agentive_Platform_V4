package com.xbank.opf.party.domain.model;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * OPF-27 (OF-04): Dynamic Client Registration (DCR) record with role-scoped permissions.
 */
public record DynamicClientRegistration(
        String clientId,
        String participantId,
        String ssaId,
        String softwareId,
        String clientName,
        String idempotencyKey,
        String requestFingerprint,
        Set<TrustFrameworkRole> grantedRoles,
        Set<String> grantedScopes,
        List<String> redirectUris,
        String jwkThumbprint,
        TrustFrameworkStatus status,
        Instant createdAt,
        Instant updatedAt
) {
    public DynamicClientRegistration {
        Objects.requireNonNull(clientId, "clientId is required");
        Objects.requireNonNull(participantId, "participantId is required");
        Objects.requireNonNull(ssaId, "ssaId is required");
        Objects.requireNonNull(softwareId, "softwareId is required");
        Objects.requireNonNull(clientName, "clientName is required");
        Objects.requireNonNull(idempotencyKey, "idempotencyKey is required");
        Objects.requireNonNull(requestFingerprint, "requestFingerprint is required");
        grantedRoles = Set.copyOf(grantedRoles);
        grantedScopes = Set.copyOf(grantedScopes);
        redirectUris = List.copyOf(redirectUris);
        status = Objects.requireNonNull(status, "status is required");
        createdAt = Objects.requireNonNull(createdAt, "createdAt is required");
        updatedAt = Objects.requireNonNull(updatedAt, "updatedAt is required");
    }

    public void assertAuthorizedForRoleAndScope(TrustFrameworkRole requiredRole, String requiredScope) {
        if (status != TrustFrameworkStatus.ACTIVE) {
            throw new TrustFrameworkRoleViolationException(
                    "DCR client is not ACTIVE (status=" + status + "): " + clientId);
        }
        if (requiredRole == null || !grantedRoles.contains(requiredRole)) {
            throw new TrustFrameworkRoleViolationException(
                    "Client " + clientId + " lacks required Trust Framework role " + requiredRole);
        }
        if (requiredScope == null || requiredScope.isBlank() || !grantedScopes.contains(requiredScope.trim())) {
            throw new TrustFrameworkRoleViolationException(
                    "Client " + clientId + " lacks required scope '" + requiredScope + "'");
        }
    }

    public static String computeRequestFingerprint(
            String softwareStatement,
            String clientName,
            Set<TrustFrameworkRole> roles,
            Set<String> scopes,
            List<String> redirectUris
    ) {
        String canonical = softwareStatement + "|" + clientName + "|"
                + roles.stream().map(Enum::name).sorted().toList() + "|"
                + scopes.stream().sorted().toList() + "|"
                + redirectUris.stream().sorted().toList();
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(canonical.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 unavailable", ex);
        }
    }
}
