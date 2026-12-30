package com.xbank.opf.party.domain.model;

import java.net.URI;
import java.time.Instant;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;

/**
 * OPF-27 (OF-04): Al Tareq Trust Framework registered directory participant.
 */
public record TrustFrameworkParticipant(
        String participantId,
        String organisationName,
        String jurisdiction,
        String directoryId,
        Set<TrustFrameworkRole> roles,
        TrustFrameworkStatus status,
        String jwksUri,
        Instant registeredAt,
        Instant updatedAt
) {
    public TrustFrameworkParticipant {
        participantId = requireNonBlank(participantId, "participantId is required");
        organisationName = requireNonBlank(organisationName, "organisationName is required");
        jurisdiction = requireNonBlank(jurisdiction, "jurisdiction is required");
        directoryId = requireNonBlank(directoryId, "directoryId is required");
        if (roles == null || roles.isEmpty()) {
            throw new TrustFrameworkValidationException("At least one Trust Framework role is required");
        }
        roles = Set.copyOf(roles);
        status = Objects.requireNonNull(status, "status is required");
        jwksUri = requireHttpsUri(jwksUri, "jwksUri");
        registeredAt = Objects.requireNonNull(registeredAt, "registeredAt is required");
        updatedAt = Objects.requireNonNull(updatedAt, "updatedAt is required");
    }

    public TrustFrameworkParticipant revoke(Instant now) {
        if (status == TrustFrameworkStatus.REVOKED) {
            throw new TrustFrameworkConflictException(
                    "Trust Framework participant already revoked: " + participantId);
        }
        return new TrustFrameworkParticipant(
                participantId, organisationName, jurisdiction, directoryId,
                roles, TrustFrameworkStatus.REVOKED, jwksUri, registeredAt, now);
    }

    public void assertActive() {
        if (status != TrustFrameworkStatus.ACTIVE) {
            throw new TrustFrameworkRoleViolationException(
                    "Trust Framework participant is not ACTIVE (status=" + status + "): " + participantId);
        }
    }

    public static String requireHttpsUri(String rawUri, String field) {
        String trimmed = requireNonBlank(rawUri, field + " is required");
        try {
            URI parsed = URI.create(trimmed);
            String scheme = parsed.getScheme() == null ? "" : parsed.getScheme().toLowerCase(Locale.ROOT);
            if (!"https".equals(scheme) || parsed.getHost() == null || parsed.getHost().isBlank()) {
                throw new TrustFrameworkValidationException(field + " must use https:// with a valid host");
            }
            return trimmed;
        } catch (IllegalArgumentException ex) {
            throw new TrustFrameworkValidationException("Malformed " + field + ": " + rawUri);
        }
    }

    private static String requireNonBlank(String value, String message) {
        if (value == null || value.isBlank()) {
            throw new TrustFrameworkValidationException(message);
        }
        return value.trim();
    }
}
