package com.xbank.opf.party.domain.model;

import java.time.Instant;
import java.util.Objects;
import java.util.Set;

/**
 * OPF-27 (OF-04): Verified Software Statement Assertion (SSA) extracted from the
 * Al Tareq Trust Framework directory assertion.
 */
public record SoftwareStatementAssertion(
        String ssaId,
        String participantId,
        String softwareId,
        Set<TrustFrameworkRole> declaredRoles,
        String jwkThumbprint,
        boolean verified,
        boolean expired,
        Instant issuedAt,
        Instant expiresAt
) {
    public SoftwareStatementAssertion {
        Objects.requireNonNull(ssaId, "ssaId is required");
        Objects.requireNonNull(participantId, "participantId is required");
        Objects.requireNonNull(softwareId, "softwareId is required");
        declaredRoles = declaredRoles == null ? Set.of() : Set.copyOf(declaredRoles);
        Objects.requireNonNull(issuedAt, "issuedAt is required");
        Objects.requireNonNull(expiresAt, "expiresAt is required");
    }

    public void validateAgainstParticipant(TrustFrameworkParticipant participant, Instant now) {
        if (!verified || expired || now.isAfter(expiresAt)) {
            throw new TrustFrameworkValidationException(
                    "Software Statement Assertion is invalid or expired: " + ssaId);
        }
        if (!participant.participantId().equals(participantId)) {
            throw new TrustFrameworkRoleViolationException(
                    "SSA participant mismatch: expected " + participant.participantId() + " got " + participantId);
        }
        if (declaredRoles.isEmpty() || !participant.roles().containsAll(declaredRoles)) {
            throw new TrustFrameworkRoleViolationException(
                    "SSA declares roles " + declaredRoles + " beyond participant directory roles " + participant.roles());
        }
    }
}
