package com.xbank.opf.party.application.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.xbank.opf.party.domain.model.ConsentOutboxEvent;
import com.xbank.opf.party.domain.model.SpendLedger;
import com.xbank.opf.party.domain.model.VrpLimitExceededException;
import com.xbank.opf.party.domain.model.VrpStateConflictException;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.ConsentDocument;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryConsentOutboxAdapter;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryConsentRepository;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryVrpRepositoryAdapter;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.SpendLedgerDocument;
import java.lang.reflect.Field;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.data.annotation.Version;

class VrpCumulativeCapOutboxTest {

    @Test
    void consentDocumentAndSpendLedgerDocumentCarryVersionOptimisticLock() throws Exception {
        Field consentVersion = ConsentDocument.class.getDeclaredField("version");
        assertNotNull(consentVersion.getAnnotation(Version.class), "ConsentDocument must have @Version");

        Field ledgerVersion = SpendLedgerDocument.class.getDeclaredField("version");
        assertNotNull(ledgerVersion.getAnnotation(Version.class), "SpendLedgerDocument must have @Version");

        ConsentDocument doc = new ConsentDocument();
        doc.setVersion(3L);
        assertEquals(3L, doc.getVersion());

        SpendLedger ledger = SpendLedger.initialize("c-1", "2026-12", new BigDecimal("500.00"), "AED", Instant.parse("2026-12-28T00:00:00Z"));
        SpendLedgerDocument ledgerDoc = SpendLedgerDocument.fromDomain(ledger);
        assertEquals("c-1", ledgerDoc.getConsentId());
        assertEquals("2026-12", ledgerDoc.getPeriodKey());
        assertEquals(ledger.remainingBalance(), ledgerDoc.toDomain().remainingBalance());
    }

    @Test
    void enforcesRollingCalendarPeriodCapAndEmitsTransactionalOutboxEvent() {
        InMemoryConsentRepository consentRepo = new InMemoryConsentRepository();
        ConsentManagementService consentService = new ConsentManagementService(consentRepo, 3600L);
        var consent = consentService.createConsent("payments", java.time.Duration.ofHours(1));
        consentService.authorizeConsent(consent.consentId());

        InMemoryVrpRepositoryAdapter vrpRepo = new InMemoryVrpRepositoryAdapter();
        InMemoryConsentOutboxAdapter outbox = new InMemoryConsentOutboxAdapter();
        MutableClock clock = new MutableClock(Instant.parse("2026-12-28T10:00:00Z"));

        VrpBillingService service = new VrpBillingService(consentService, vrpRepo, outbox, 50, true, clock);
        service.registerMandate(consent.consentId(), new BigDecimal("400.00"), new BigDecimal("500.00"), "AED", Set.of("DEWA"));

        // First payment of 300.00 in 2026-12 succeeds and writes evt.of.consent.v1 with remaining 200.00
        service.submitBillPayment(consent.consentId(), "idem-dec-1", "DEWA", "BILL-1", new BigDecimal("300.00"), "AED");
        List<ConsentOutboxEvent> events = outbox.findByConsentId(consent.consentId());
        assertEquals(1, events.size());
        assertEquals("evt.of.consent.v1", events.get(0).topic());
        assertEquals("2026-12", events.get(0).periodKey());
        assertEquals(0, new BigDecimal("300.00").compareTo(events.get(0).cumulativeSpentAmount()));
        assertEquals(0, new BigDecimal("200.00").compareTo(events.get(0).remainingBalance()));

        // Second payment of 250.00 in 2026-12 exceeds 500.00 cumulative cap -> VrpLimitExceededException (HTTP 422)
        assertThrows(VrpLimitExceededException.class, () ->
                service.submitBillPayment(consent.consentId(), "idem-dec-2", "DEWA", "BILL-2", new BigDecimal("250.00"), "AED"));
        assertEquals(1, outbox.findByConsentId(consent.consentId()).size(), "Rejected payment must not write outbox event");

        // Roll calendar period to 2027-01 -> cumulative spend resets and 250.00 succeeds
        clock.setInstant(Instant.parse("2027-01-02T10:00:00Z"));
        service.submitBillPayment(consent.consentId(), "idem-jan-1", "DEWA", "BILL-3", new BigDecimal("250.00"), "AED");
        List<ConsentOutboxEvent> afterRollover = outbox.findByConsentId(consent.consentId());
        assertEquals(2, afterRollover.size());
        assertEquals("2027-01", afterRollover.get(1).periodKey());
        assertEquals(0, new BigDecimal("250.00").compareTo(afterRollover.get(1).remainingBalance()));

        // Stale version optimistic lock conflict on SpendLedger
        SpendLedger current = SpendLedger.initialize("c-2", "2026-12", new BigDecimal("500.00"), "AED", clock.instant());
        assertThrows(VrpStateConflictException.class, () ->
                current.recordSpend(new BigDecimal("10.00"), "2026-12", 99L, clock.instant()));
        assertTrue(current.remainingBalance().compareTo(BigDecimal.ZERO) > 0);
    }

    private static final class MutableClock extends Clock {
        private Instant current;

        private MutableClock(Instant initial) {
            this.current = initial;
        }

        void setInstant(Instant next) {
            this.current = next;
        }

        @Override
        public ZoneOffset getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(java.time.ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return current;
        }
    }
}
