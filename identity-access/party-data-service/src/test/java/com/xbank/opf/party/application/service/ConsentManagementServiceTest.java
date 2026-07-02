package com.xbank.opf.party.application.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.xbank.opf.party.domain.model.Consent;
import com.xbank.opf.party.domain.model.ConsentStateException;
import com.xbank.opf.party.domain.model.ConsentStatus;
import com.xbank.opf.party.domain.model.InvalidConsentScopeException;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryConsentRepository;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;

class ConsentManagementServiceTest {
    private static final Instant NOW = Instant.parse("2026-07-02T08:00:00Z");

    @Test
    void createsConsentAwaitingAuthorisationWithDefaultScopes() {
        ConsentManagementService service = serviceAt(NOW, new InMemoryConsentRepository());

        Consent consent = service.createConsent(null, null);

        assertThat(consent.consentId()).startsWith("c-");
        assertThat(consent.status()).isEqualTo(ConsentStatus.AWAITING_AUTHORISATION);
        assertThat(consent.scope().asOAuthScope()).isEqualTo("accounts balances transactions");
        assertThat(consent.createdAt()).isEqualTo(NOW);
        assertThat(consent.expiresAt()).isEqualTo(NOW.plus(Duration.ofMinutes(15)));
        assertThat(consent.requiresReauthentication()).isTrue();
    }

    @Test
    void authorisesConsentAndValidatesRequestedScopeSubset() {
        InMemoryConsentRepository repository = new InMemoryConsentRepository();
        ConsentManagementService service = serviceAt(NOW, repository);
        Consent consent = service.createConsent("accounts balances", Duration.ofMinutes(10));

        Consent authorised = service.authorizeConsent(consent.consentId());
        Consent validated = service.validateAuthorizedConsent(consent.consentId(), "accounts");

        assertThat(authorised.status()).isEqualTo(ConsentStatus.AUTHORISED);
        assertThat(authorised.authorisedAt()).isEqualTo(NOW);
        assertThat(validated.status()).isEqualTo(ConsentStatus.AUTHORISED);
        assertThat(validated.requiresReauthentication()).isFalse();
    }

    @Test
    void rejectsScopeOutsideAuthorisedConsent() {
        ConsentManagementService service = serviceAt(NOW, new InMemoryConsentRepository());
        Consent consent = service.createConsent("accounts", Duration.ofMinutes(10));
        service.authorizeConsent(consent.consentId());

        assertThatThrownBy(() -> service.validateAuthorizedConsent(consent.consentId(), "payments"))
                .isInstanceOf(InvalidConsentScopeException.class)
                .hasMessageContaining("outside the authorised consent scope");
    }

    @Test
    void expiresConsentAndRequiresReauthentication() {
        InMemoryConsentRepository repository = new InMemoryConsentRepository();
        ConsentManagementService creationService = serviceAt(NOW, repository);
        Consent consent = creationService.createConsent("accounts", Duration.ofMinutes(1));

        ConsentManagementService expiredService = serviceAt(NOW.plus(Duration.ofMinutes(2)), repository);
        Consent expired = expiredService.getConsent(consent.consentId());

        assertThat(expired.status()).isEqualTo(ConsentStatus.EXPIRED);
        assertThat(expired.requiresReauthentication()).isTrue();
        assertThatThrownBy(() -> expiredService.authorizeConsent(consent.consentId()))
                .isInstanceOf(ConsentStateException.class)
                .hasMessageContaining("re-authentication");
    }

    @Test
    void revokesConsentAsTerminalState() {
        ConsentManagementService service = serviceAt(NOW, new InMemoryConsentRepository());
        Consent consent = service.createConsent("accounts", Duration.ofMinutes(10));
        service.authorizeConsent(consent.consentId());

        Consent revoked = service.revokeConsent(consent.consentId());

        assertThat(revoked.status()).isEqualTo(ConsentStatus.REVOKED);
        assertThat(revoked.revokedAt()).isEqualTo(NOW);
        assertThat(revoked.requiresReauthentication()).isTrue();
        assertThatThrownBy(() -> service.authorizeConsent(consent.consentId()))
                .isInstanceOf(ConsentStateException.class)
                .hasMessageContaining("Revoked consent");
    }

    private ConsentManagementService serviceAt(Instant instant, InMemoryConsentRepository repository) {
        return new ConsentManagementService(
                repository,
                Clock.fixed(instant, ZoneOffset.UTC),
                Duration.ofMinutes(15)
        );
    }
}
