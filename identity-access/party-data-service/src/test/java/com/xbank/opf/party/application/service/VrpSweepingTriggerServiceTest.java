package com.xbank.opf.party.application.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.xbank.opf.party.domain.model.VrpLimitExceededException;
import com.xbank.opf.party.domain.model.VrpStateConflictException;
import com.xbank.opf.party.domain.model.VrpSweepingOutboxEvent;
import com.xbank.opf.party.domain.model.VrpSweepingRule;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryConsentRepository;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryVrpRepositoryAdapter;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryVrpSweepingOutboxAdapter;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;

class VrpSweepingTriggerServiceTest {

    @Test
    void triggersSweepingPaymentBelowThresholdAndWritesOutboxEventAtomically() {
        InMemoryConsentRepository consentRepo = new InMemoryConsentRepository();
        ConsentManagementService consentService = new ConsentManagementService(consentRepo, 3600L);
        var consent = consentService.createConsent("payments", Duration.ofHours(1));
        consentService.authorizeConsent(consent.consentId());

        InMemoryVrpRepositoryAdapter vrpRepo = new InMemoryVrpRepositoryAdapter();
        VrpBillingService billingService = new VrpBillingService(consentService, vrpRepo);
        billingService.registerMandate(consent.consentId(), new BigDecimal("500.00"), new BigDecimal("1000.00"), "AED", Set.of("SWEEP-ACCT-1"));

        InMemoryVrpSweepingOutboxAdapter outbox = new InMemoryVrpSweepingOutboxAdapter();
        Clock fixedClock = Clock.fixed(Instant.parse("2026-12-28T06:00:00Z"), ZoneOffset.UTC);
        VrpSweepingTriggerService service = new VrpSweepingTriggerService(consentService, vrpRepo, outbox, fixedClock);

        VrpSweepingRule rule = VrpSweepingRule.create(
                consent.consentId(), "SWEEP-ACCT-1", new BigDecimal("500.00"), "AED");

        // Balance >= threshold -> no sweep
        Optional<VrpSweepingOutboxEvent> noOp = service.evaluateAndTriggerSweep(rule, new BigDecimal("650.00"), 0L);
        assertTrue(noOp.isEmpty());
        assertTrue(outbox.findByConsentId(consent.consentId()).isEmpty());

        // Balance 350.00 < threshold 500.00 -> sweeps 150.00 and writes evt.of.consent.v1 with SWEEPING_PAYMENT_INITIATED
        Optional<VrpSweepingOutboxEvent> triggered = service.evaluateAndTriggerSweep(rule, new BigDecimal("350.00"), 0L);
        assertTrue(triggered.isPresent());
        VrpSweepingOutboxEvent evt = triggered.get();
        assertEquals("evt.of.consent.v1", evt.topic());
        assertEquals("SWEEPING_PAYMENT_INITIATED", evt.status());
        assertEquals(0, new BigDecimal("150.00").compareTo(evt.sweepAmount()));
        List<VrpSweepingOutboxEvent> persisted = outbox.findByConsentId(consent.consentId());
        assertEquals(1, persisted.size());

        // Stale optimistic lock version -> VrpStateConflictException
        assertThrows(VrpStateConflictException.class, () ->
                service.evaluateAndTriggerSweep(rule, new BigDecimal("350.00"), 0L));

        // Exceeding periodic ceiling -> VrpLimitExceededException and no new outbox event
        VrpSweepingRule hugeRule = VrpSweepingRule.create(
                consent.consentId(), "SWEEP-ACCT-1", new BigDecimal("1500.00"), "AED");
        assertThrows(VrpLimitExceededException.class, () ->
                service.evaluateAndTriggerSweep(hugeRule, new BigDecimal("100.00"), 1L));
        assertEquals(1, outbox.findByConsentId(consent.consentId()).size());
        assertFalse(persisted.isEmpty());
    }
}
