package com.xbank.opf.party.domain.model;

import java.time.Duration;
import java.time.Instant;
import java.util.Objects;

public record Consent(
        String consentId,
        ConsentScope scope,
        ConsentStatus status,
        Instant createdAt,
        Instant expiresAt,
        Instant authorisedAt,
        Instant revokedAt,
        long version
) {
    public Consent(
            String consentId,
            ConsentScope scope,
            ConsentStatus status,
            Instant createdAt,
            Instant expiresAt,
            Instant authorisedAt,
            Instant revokedAt
    ) {
        this(consentId, scope, status, createdAt, expiresAt, authorisedAt, revokedAt, 0L);
    }

    public Consent {
        if (consentId == null || consentId.isBlank()) {
            throw new IllegalArgumentException("Consent id is required");
        }
        Objects.requireNonNull(scope, "Consent scope is required");
        Objects.requireNonNull(status, "Consent status is required");
        Objects.requireNonNull(createdAt, "Consent creation time is required");
        Objects.requireNonNull(expiresAt, "Consent expiry time is required");
        if (!expiresAt.isAfter(createdAt)) {
            throw new IllegalArgumentException("Consent expiry must be after creation time");
        }
        if (version < 0L) {
            throw new IllegalArgumentException("Consent version must be >= 0");
        }
    }

    public static Consent create(String consentId, ConsentScope scope, Instant now, Duration ttl) {
        Objects.requireNonNull(now, "Consent creation time is required");
        Objects.requireNonNull(ttl, "Consent ttl is required");
        if (ttl.isZero() || ttl.isNegative()) {
            throw new IllegalArgumentException("Consent ttl must be positive");
        }
        return new Consent(
                consentId,
                scope,
                ConsentStatus.AWAITING_AUTHORISATION,
                now,
                now.plus(ttl),
                null,
                null,
                0L
        );
    }

    public Consent authorize(Instant now) {
        Consent current = expireIfNeeded(now);
        if (current.status == ConsentStatus.EXPIRED) {
            throw new ConsentStateException("Consent expired; re-authentication is required");
        }
        if (current.status == ConsentStatus.REVOKED) {
            throw new ConsentStateException("Revoked consent cannot be authorised");
        }
        if (current.status == ConsentStatus.AUTHORISED) {
            return current;
        }
        return new Consent(
                consentId,
                scope,
                ConsentStatus.AUTHORISED,
                createdAt,
                expiresAt,
                now,
                revokedAt,
                current.version + 1L
        );
    }

    public Consent revoke(Instant now) {
        Objects.requireNonNull(now, "Consent revocation time is required");
        if (status == ConsentStatus.REVOKED) {
            return this;
        }
        return new Consent(
                consentId,
                scope,
                ConsentStatus.REVOKED,
                createdAt,
                expiresAt,
                authorisedAt,
                now,
                version + 1L
        );
    }

    public Consent expireIfNeeded(Instant now) {
        Objects.requireNonNull(now, "Consent evaluation time is required");
        if (status == ConsentStatus.REVOKED || status == ConsentStatus.EXPIRED || now.isBefore(expiresAt)) {
            return this;
        }
        return new Consent(
                consentId,
                scope,
                ConsentStatus.EXPIRED,
                createdAt,
                expiresAt,
                authorisedAt,
                revokedAt,
                version + 1L
        );
    }

    public Consent requireAuthorisedFor(ConsentScope requestedScope, Instant now) {
        Consent current = expireIfNeeded(now);
        if (current.status != ConsentStatus.AUTHORISED) {
            throw new ConsentStateException("Consent is not authorised; re-authentication is required");
        }
        if (!current.scope.includes(requestedScope)) {
            throw new InvalidConsentScopeException("Requested scope is outside the authorised consent scope");
        }
        return current;
    }

    public boolean requiresReauthentication() {
        return status != ConsentStatus.AUTHORISED;
    }
}
