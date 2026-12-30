package com.xbank.opf.party.application.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.xbank.opf.party.domain.model.VrpConsentExpirationOutboxEvent;
import com.xbank.opf.party.domain.model.VrpStateConflictException;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryConsentRepository;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryVrpConsentExpirationOutboxAdapter;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryVrpRepositoryAdapter;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;

class VrpConsentExpirationMonitorServiceTest {

    @Test
    void emitsExpirationWarningUnder7DaysWithHistoricalRenewalRecommendationAndOptimisticLock() {
        Clock fixedClock = Clock.fixed(Instant.parse("2026-12-28T06:00:00Z"), ZoneOffset.UTC);
        InMemoryConsentRepository consentRepo = new InMemoryConsentRepository();
        ConsentManagementService consentService = new ConsentManagementService(consentRepo, fixedClock, Duration.ofDays(30));

        // Expiring in 5 days (< 7 days)
        var expiringSoon = consentService.createConsent("payments", Duration.ofDays(5));
        consentService.authorizeConsent(expiringSoon.consentId());

        // Expiring in 14 days (>= 7 days)
        var healthy = consentService.createConsent("payments", Duration.ofDays(14));
        consentService.authorizeConsent(healthy.consentId());

        InMemoryVrpRepositoryAdapter vrpRepo = new InMemoryVrpRepositoryAdapter();
        VrpBillingService billingService = new VrpBillingService(consentService, vrpRepo, 50, true, fixedClock);
        billingService.registerMandate(expiringSoon.consentId(), new BigDecimal("500.00"), new BigDecimal("1000.00"), "AED", Set.of("DEWA"));
        billingService.registerMandate(healthy.consentId(), new BigDecimal("500.00"), new BigDecimal("1000.00"), "AED", Set.of("DEWA"));

        InMemoryVrpConsentExpirationOutboxAdapter outbox = new InMemoryVrpConsentExpirationOutboxAdapter();
        VrpConsentExpirationMonitorService monitor = new VrpConsentExpirationMonitorService(
                consentRepo, vrpRepo, outbox, fixedClock);

        // Healthy consent (>= 7 days remaining) -> no warning
        assertTrue(monitor.evaluateExpiration(healthy.consentId(), List.of(new BigDecimal("400.00")), 0L).isEmpty());
        assertTrue(outbox.findByConsentId(healthy.consentId()).isEmpty());

        // Stale version -> VrpStateConflictException
        assertThrows(VrpStateConflictException.class, () ->
                monitor.evaluateExpiration(expiringSoon.consentId(), List.of(new BigDecimal("400.00")), 99L));
        assertTrue(outbox.findByConsentId(expiringSoon.consentId()).isEmpty());

        // Expiring in 5 days -> emits evt.of.consent.v1 with CONSENT_EXPIRATION_WARNING_EMITTED
        // Historical spends [400.00, 500.00] -> peak 500.00 * 1.10 headroom = 550.00 AED
        Optional<VrpConsentExpirationOutboxEvent> emitted = monitor.evaluateExpiration(
                expiringSoon.consentId(),
                List.of(new BigDecimal("400.00"), new BigDecimal("500.00")),
                0L);
        assertTrue(emitted.isPresent());
        VrpConsentExpirationOutboxEvent evt = emitted.get();
        assertEquals("evt.of.consent.v1", evt.topic());
        assertEquals("CONSENT_EXPIRATION_WARNING_EMITTED", evt.status());
        assertEquals(0, new BigDecimal("550.00").compareTo(evt.recommendedPeriodicLimit()));
        assertEquals(1, outbox.findByConsentId(expiringSoon.consentId()).size());
    }
}
