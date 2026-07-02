package com.xbank.opf.party.application.service;

import com.xbank.opf.party.application.port.in.ManageConsentUseCase;
import com.xbank.opf.party.domain.model.Consent;
import com.xbank.opf.party.domain.model.ConsentNotFoundException;
import com.xbank.opf.party.domain.model.ConsentScope;
import com.xbank.opf.party.domain.port.out.ConsentRepositoryPort;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

@Service
public class ConsentManagementService implements ManageConsentUseCase {
    private static final String CONSENT_ID_PREFIX = "c-";

    private final ConsentRepositoryPort repository;
    private final Clock clock;
    private final Duration defaultTtl;

    @Autowired
    public ConsentManagementService(
            ConsentRepositoryPort repository,
            @Value("${opf.consent.default-ttl-minutes:15}") long defaultTtlMinutes
    ) {
        this(repository, Clock.systemUTC(), Duration.ofMinutes(defaultTtlMinutes));
    }

    ConsentManagementService(ConsentRepositoryPort repository, Clock clock, Duration defaultTtl) {
        if (defaultTtl.isZero() || defaultTtl.isNegative()) {
            throw new IllegalArgumentException("Default consent ttl must be positive");
        }
        this.repository = repository;
        this.clock = clock;
        this.defaultTtl = defaultTtl;
    }

    @Override
    public Consent createConsent(String requestedScopes, Duration ttl) {
        Instant now = clock.instant();
        Duration effectiveTtl = ttl == null ? defaultTtl : ttl;
        Consent consent = Consent.create(
                CONSENT_ID_PREFIX + UUID.randomUUID(),
                ConsentScope.parseOrDefault(requestedScopes),
                now,
                effectiveTtl
        );
        return repository.save(consent);
    }

    @Override
    public Consent authorizeConsent(String consentId) {
        Instant now = clock.instant();
        return repository.save(loadConsent(consentId, now).authorize(now));
    }

    @Override
    public Consent revokeConsent(String consentId) {
        Instant now = clock.instant();
        return repository.save(loadConsent(consentId, now).revoke(now));
    }

    @Override
    public Consent getConsent(String consentId) {
        return loadConsent(consentId, clock.instant());
    }

    @Override
    public Consent validateAuthorizedConsent(String consentId, String requestedScopes) {
        Instant now = clock.instant();
        ConsentScope scope = ConsentScope.parseRequired(requestedScopes);
        return repository.save(loadConsent(consentId, now).requireAuthorisedFor(scope, now));
    }

    private Consent loadConsent(String consentId, Instant now) {
        Consent consent = repository.findById(consentId)
                .orElseThrow(() -> new ConsentNotFoundException(consentId));
        Consent refreshed = consent.expireIfNeeded(now);
        if (!refreshed.equals(consent)) {
            repository.save(refreshed);
        }
        return refreshed;
    }
}
