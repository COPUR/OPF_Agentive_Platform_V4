package com.xbank.opf.party.application.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.xbank.opf.party.domain.model.Consent;
import com.xbank.opf.party.domain.model.PaymentConsentBindingAuditRecord;
import com.xbank.opf.party.domain.model.PaymentConsentBindingException;
import com.xbank.opf.party.domain.model.PaymentInitiationBindingRequest;
import com.xbank.opf.party.domain.model.PaymentInitiationReceipt;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryConsentRepository;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryPaymentConsentBindingAuditAdapter;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryPaymentInitiationBindingAdapter;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Unit and concurrency tests for OPF-136 tamper-evident SHA-256 hash-chained payment consent binding audit trail.
 */
class PaymentConsentBindingAuditTrailTest {

    private static final Instant BASE_TIME = Instant.parse("2026-12-30T14:00:00Z");

    private InMemoryConsentRepository consentRepository;
    private ConsentManagementService consentService;
    private InMemoryPaymentInitiationBindingAdapter bindingAdapter;
    private InMemoryPaymentConsentBindingAuditAdapter auditAdapter;
    private PaymentInitiationConsentBindingService service;

    @BeforeEach
    void setUp() {
        Clock fixedClock = Clock.fixed(BASE_TIME, ZoneOffset.UTC);
        consentRepository = new InMemoryConsentRepository();
        consentService = new ConsentManagementService(consentRepository, fixedClock, Duration.ofMinutes(30));
        bindingAdapter = new InMemoryPaymentInitiationBindingAdapter();
        auditAdapter = new InMemoryPaymentConsentBindingAuditAdapter();
        service = new PaymentInitiationConsentBindingService(consentRepository, bindingAdapter, auditAdapter, fixedClock);
    }

    @Test
    void chainsGenesisHashThroughGrantedReplayConflictAndReplayDenialStateTransitions() {
        Consent consent = consentService.createConsent("payments", Duration.ofHours(1));
        consentService.authorizeConsent(consent.consentId());

        // 1. Initial binding: AUTHORISED -> CONSUMED
        PaymentInitiationReceipt initial = service.initiatePayment(new PaymentInitiationBindingRequest(
                consent.consentId(), "idem-136-1", "AE070331234567890123456",
                new BigDecimal("500.00"), "AED", "tpp-pisp-136", consent.consentId(), "ix-136-1"));
        assertEquals(1L, initial.auditSequence());
        assertEquals(64, initial.auditHash().length());

        // 2. Safe idempotent retry: CONSUMED -> CONSUMED
        PaymentInitiationReceipt retry = service.initiatePayment(new PaymentInitiationBindingRequest(
                consent.consentId(), "idem-136-1", "AE070331234567890123456",
                new BigDecimal("500.0"), "aed", "tpp-pisp-136", consent.consentId(), "ix-136-2"));
        assertEquals(2L, retry.auditSequence());
        assertNotEquals(initial.auditHash(), retry.auditHash());

        // 3. Mutated payload with same key: 409 CONFLICT, CONSUMED -> CONSUMED
        PaymentConsentBindingException conflict = assertThrows(PaymentConsentBindingException.class, () ->
                service.initiatePayment(new PaymentInitiationBindingRequest(
                        consent.consentId(), "idem-136-1", "AE070331234567890123456",
                        new BigDecimal("999.00"), "AED", "tpp-pisp-136", consent.consentId(), "ix-136-3")));
        assertEquals("IDEMPOTENCY_PAYLOAD_CONFLICT", conflict.reasonCode());
        assertTrue(conflict.isConflict());
        assertEquals(64, conflict.entryHash().length());

        // 4. Replay of single-use consent with new key: 403 FORBIDDEN, CONSUMED -> CONSUMED
        PaymentConsentBindingException replay = assertThrows(PaymentConsentBindingException.class, () ->
                service.initiatePayment(new PaymentInitiationBindingRequest(
                        consent.consentId(), "idem-136-2", "AE070331234567890123456",
                        new BigDecimal("500.00"), "AED", "tpp-pisp-136", consent.consentId(), "ix-136-4")));
        assertEquals("CONSENT_ALREADY_CONSUMED", replay.reasonCode());
        assertFalse(replay.isConflict());
        assertEquals(64, replay.entryHash().length());

        // Verify entire chain links cryptographically from GENESIS_HASH
        assertTrue(service.verifyAuditIntegrity());
        List<PaymentConsentBindingAuditRecord> trail = service.getAuditTrail(consent.consentId());
        assertEquals(4, trail.size());
        assertEquals(4, auditAdapter.findAll().size());
        assertEquals(3, service.getAuditTrailByIdempotencyKey("idem-136-1").size());
        assertEquals(1, service.getAuditTrailByIdempotencyKey("idem-136-2").size());

        assertEquals(PaymentConsentBindingAuditRecord.GENESIS_HASH, trail.get(0).previousHash());
        assertEquals("AUTHORISED", trail.get(0).fromState());
        assertEquals("CONSUMED", trail.get(0).toState());
        assertFalse(trail.get(0).isStatePreserved());
        assertEquals(initial.paymentId(), trail.get(0).paymentId());
        assertEquals(initial.auditHash(), trail.get(0).entryHash());

        assertEquals(trail.get(0).entryHash(), trail.get(1).previousHash());
        assertEquals("CONSUMED", trail.get(1).fromState());
        assertEquals("CONSUMED", trail.get(1).toState());
        assertTrue(trail.get(1).isStatePreserved());
        assertEquals(retry.auditHash(), trail.get(1).entryHash());

        assertEquals(trail.get(1).entryHash(), trail.get(2).previousHash());
        assertEquals("CONSUMED", trail.get(2).fromState());
        assertEquals("CONSUMED", trail.get(2).toState());
        assertTrue(trail.get(2).isStatePreserved());
        assertEquals(conflict.entryHash(), trail.get(2).entryHash());

        assertEquals(trail.get(2).entryHash(), trail.get(3).previousHash());
        assertEquals("CONSUMED", trail.get(3).fromState());
        assertEquals("CONSUMED", trail.get(3).toState());
        assertTrue(trail.get(3).isStatePreserved());
        assertEquals(replay.entryHash(), trail.get(3).entryHash());
    }

    @Test
    void recordsExactPreservedLifecycleStatesOnAllFailClosedDenialsAndDetectsChainTampering() {
        // Consent awaiting authorisation -> AWAITING_AUTHORISATION -> AWAITING_AUTHORISATION
        Consent awaiting = consentService.createConsent("payments", Duration.ofHours(1));
        assertThrows(PaymentConsentBindingException.class, () ->
                service.initiatePayment(new PaymentInitiationBindingRequest(
                        awaiting.consentId(), "idem-na", "AE070331234567890123456",
                        new BigDecimal("10.00"), "AED", "tpp-1", awaiting.consentId(), "ix-na")));
        PaymentConsentBindingAuditRecord awaitingRec = service.getAuditTrail(awaiting.consentId()).get(0);
        assertEquals("AWAITING_AUTHORISATION", awaitingRec.fromState());
        assertEquals("AWAITING_AUTHORISATION", awaitingRec.toState());
        assertTrue(awaitingRec.isStatePreserved());

        // Revoked consent -> REVOKED -> REVOKED
        Consent revoked = consentService.createConsent("payments", Duration.ofHours(1));
        consentService.authorizeConsent(revoked.consentId());
        consentService.revokeConsent(revoked.consentId());
        assertThrows(PaymentConsentBindingException.class, () ->
                service.initiatePayment(new PaymentInitiationBindingRequest(
                        revoked.consentId(), "idem-rev", "AE070331234567890123456",
                        new BigDecimal("10.00"), "AED", "tpp-1", revoked.consentId(), "ix-rev")));
        PaymentConsentBindingAuditRecord revRec = service.getAuditTrail(revoked.consentId()).get(0);
        assertEquals("REVOKED", revRec.fromState());
        assertEquals("REVOKED", revRec.toState());

        // Insufficient scope -> AUTHORISED -> AUTHORISED
        Consent wrongScope = consentService.createConsent("accounts", Duration.ofHours(1));
        consentService.authorizeConsent(wrongScope.consentId());
        assertThrows(PaymentConsentBindingException.class, () ->
                service.initiatePayment(new PaymentInitiationBindingRequest(
                        wrongScope.consentId(), "idem-sc", "AE070331234567890123456",
                        new BigDecimal("10.00"), "AED", "tpp-1", wrongScope.consentId(), "ix-sc")));
        PaymentConsentBindingAuditRecord scopeRec = service.getAuditTrail(wrongScope.consentId()).get(0);
        assertEquals("AUTHORISED", scopeRec.fromState());
        assertEquals("AUTHORISED", scopeRec.toState());

        // Expired consent -> EXPIRED -> EXPIRED
        Consent expiring = consentService.createConsent("payments", Duration.ofMinutes(5));
        consentService.authorizeConsent(expiring.consentId());
        PaymentInitiationConsentBindingService laterService = new PaymentInitiationConsentBindingService(
                consentRepository, bindingAdapter, auditAdapter,
                Clock.fixed(BASE_TIME.plus(Duration.ofMinutes(10)), ZoneOffset.UTC));
        assertThrows(PaymentConsentBindingException.class, () ->
                laterService.initiatePayment(new PaymentInitiationBindingRequest(
                        expiring.consentId(), "idem-exp", "AE070331234567890123456",
                        new BigDecimal("10.00"), "AED", "tpp-1", expiring.consentId(), "ix-exp")));
        PaymentConsentBindingAuditRecord expRec = laterService.getAuditTrail(expiring.consentId()).get(0);
        assertEquals("EXPIRED", expRec.fromState());
        assertEquals("EXPIRED", expRec.toState());

        assertTrue(service.verifyAuditIntegrity());

        // Domain record integrity and invalid sequence/algorithm guards
        assertTrue(awaitingRec.verifyIntegrity(PaymentConsentBindingAuditRecord.GENESIS_HASH));
        assertFalse(awaitingRec.verifyIntegrity("deadbeef"));
        PaymentConsentBindingAuditRecord tampered = new PaymentConsentBindingAuditRecord(
                awaitingRec.sequence(), awaitingRec.auditId(), awaitingRec.consentId(), awaitingRec.paymentId(),
                awaitingRec.idempotencyKey(), awaitingRec.clientId(), awaitingRec.interactionId(),
                awaitingRec.outcome(), awaitingRec.fromState(), awaitingRec.toState(),
                "TAMPERED_REASON", awaitingRec.payloadFingerprint(),
                awaitingRec.previousHash(), awaitingRec.entryHash(), awaitingRec.recordedAt()
        );
        assertFalse(tampered.verifyIntegrity(PaymentConsentBindingAuditRecord.GENESIS_HASH));
        assertThrows(IllegalArgumentException.class, () -> new PaymentConsentBindingAuditRecord(
                0L, "aud-0", "c-1", null, "k-1", "tpp-1", "ix-1",
                PaymentConsentBindingAuditRecord.Outcome.DENIED, "UNKNOWN", "UNKNOWN", "ERR", "",
                PaymentConsentBindingAuditRecord.GENESIS_HASH, "hash", BASE_TIME));
        assertThrows(IllegalStateException.class, () ->
                PaymentConsentBindingAuditRecord.digestHex("probe", "NO_SUCH_DIGEST_ALGO"));

        // Injecting a broken-sequence entry via record() breaks verifyChainIntegrity()
        InMemoryPaymentConsentBindingAuditAdapter brokenSeqAdapter = new InMemoryPaymentConsentBindingAuditAdapter();
        brokenSeqAdapter.record(PaymentConsentBindingAuditRecord.create(
                2L, "aud-gap", "c-gap", null, "k-gap", "tpp-1", "ix-gap",
                PaymentConsentBindingAuditRecord.Outcome.DENIED, "UNKNOWN", "UNKNOWN", "ERR", "",
                PaymentConsentBindingAuditRecord.GENESIS_HASH, BASE_TIME));
        assertFalse(brokenSeqAdapter.verifyChainIntegrity());

        // Injecting a tampered-hash entry via record() breaks verifyChainIntegrity()
        InMemoryPaymentConsentBindingAuditAdapter brokenHashAdapter = new InMemoryPaymentConsentBindingAuditAdapter();
        brokenHashAdapter.record(tampered);
        assertFalse(brokenHashAdapter.verifyChainIntegrity());
    }

    @Test
    void preservesMonotonicTamperEvidentHashChainUnderConcurrentBindingAndReplayLoad() throws Exception {
        Consent consent = consentService.createConsent("payments", Duration.ofHours(1));
        consentService.authorizeConsent(consent.consentId());

        int threads = 8;
        CountDownLatch gate = new CountDownLatch(1);
        try (ExecutorService pool = Executors.newFixedThreadPool(threads)) {
            List<Future<String>> futures = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                final String key = (i % 2 == 0) ? "idem-conc-shared" : "idem-conc-unique-" + i;
                final String ix = "ix-conc-" + i;
                futures.add(pool.submit(() -> {
                    gate.await();
                    try {
                        return service.initiatePayment(new PaymentInitiationBindingRequest(
                                consent.consentId(), key, "AE070331234567890123456",
                                new BigDecimal("200.00"), "AED", "tpp-conc", consent.consentId(), ix)).auditHash();
                    } catch (PaymentConsentBindingException ex) {
                        return ex.entryHash();
                    }
                }));
            }
            gate.countDown();
            List<String> hashes = new ArrayList<>();
            for (Future<String> f : futures) {
                String hash = f.get();
                assertNotNull(hash);
                assertEquals(64, hash.length());
                hashes.add(hash);
            }
            assertEquals(threads, hashes.stream().distinct().count());
        }

        assertTrue(service.verifyAuditIntegrity());
        List<PaymentConsentBindingAuditRecord> trail = service.getAuditTrail(consent.consentId());
        assertEquals(threads, trail.size());
        for (int i = 0; i < trail.size(); i++) {
            assertEquals(i + 1L, trail.get(i).sequence());
        }
    }
}
