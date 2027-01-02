package com.xbank.opf.party.application.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.xbank.opf.party.application.port.in.BindPaymentInitiationConsentUseCase;
import com.xbank.opf.party.domain.model.Consent;
import com.xbank.opf.party.domain.model.PaymentBindingFailureCategory;
import com.xbank.opf.party.domain.model.PaymentBindingObservabilitySnapshot;
import com.xbank.opf.party.domain.model.PaymentConsentBindingException;
import com.xbank.opf.party.domain.model.PaymentIdempotencyDisabledException;
import com.xbank.opf.party.domain.model.PaymentIdempotencyRecord;
import com.xbank.opf.party.domain.model.PaymentIdempotencyRecordNotFoundException;
import com.xbank.opf.party.domain.model.PaymentInitiationBindingRequest;
import com.xbank.opf.party.domain.model.PaymentInitiationReceipt;
import com.xbank.opf.party.domain.port.out.ConsentRepositoryPort;
import com.xbank.opf.party.domain.port.out.PaymentIdempotencyPort;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryConsentRepository;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryPaymentConsentBindingAuditAdapter;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryPaymentIdempotencyAdapter;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryPaymentInitiationBindingAdapter;
import com.xbank.opf.party.infrastructure.adapter.out.telemetry.InMemoryPaymentBindingObservabilityAdapter;
import com.xbank.opf.party.infrastructure.config.PartyCapacityConfig;
import com.xbank.opf.party.infrastructure.config.PartyModuleProperties;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.context.properties.bind.validation.BindValidationException;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.validation.autoconfigure.ValidationAutoConfiguration;
import org.springframework.context.annotation.Configuration;

/**
 * Unit, domain, concurrency, reservation ownership, kill-switch, Twelve-Factor config,
 * and Layer 1 I/O budget tests for OPF-151 payment initiation consent binding idempotency.
 */
class PaymentConsentBindingIdempotencyTest {

    private static final Instant BASE_TIME = Instant.parse("2027-01-02T17:00:00Z");
    private static final String VALID_TRACEPARENT = "00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01";

    private InMemoryConsentRepository consentRepository;
    private ConsentManagementService consentService;
    private InMemoryPaymentInitiationBindingAdapter bindingAdapter;
    private InMemoryPaymentConsentBindingAuditAdapter auditAdapter;
    private InMemoryPaymentBindingObservabilityAdapter observabilityAdapter;
    private InMemoryPaymentIdempotencyAdapter idempotencyAdapter;
    private PaymentInitiationConsentBindingService service;

    @BeforeEach
    void setUp() {
        Clock fixedClock = Clock.fixed(BASE_TIME, ZoneOffset.UTC);
        consentRepository = new InMemoryConsentRepository();
        consentService = new ConsentManagementService(consentRepository, fixedClock, Duration.ofMinutes(30));
        bindingAdapter = new InMemoryPaymentInitiationBindingAdapter();
        auditAdapter = new InMemoryPaymentConsentBindingAuditAdapter();
        observabilityAdapter = new InMemoryPaymentBindingObservabilityAdapter();
        idempotencyAdapter = new InMemoryPaymentIdempotencyAdapter(64);
        service = new PaymentInitiationConsentBindingService(
                consentRepository,
                bindingAdapter,
                auditAdapter,
                observabilityAdapter,
                idempotencyAdapter,
                fixedClock,
                true,
                50,
                0.50d,
                4,
                true,
                Duration.ofMinutes(30)
        );
    }

    @Test
    void validatesDomainRecordInvariantsFailureTaxonomyAdapterOwnershipAndNoopPort() {
        assertTrue(PaymentIdempotencyRecord.isValidKey("idem-151_a:b.c"));
        assertFalse(PaymentIdempotencyRecord.isValidKey(null));
        assertFalse(PaymentIdempotencyRecord.isValidKey(""));
        assertFalse(PaymentIdempotencyRecord.isValidKey("   "));
        assertFalse(PaymentIdempotencyRecord.isValidKey("key with spaces"));
        assertFalse(PaymentIdempotencyRecord.isValidKey("key\r\ninjected"));
        assertFalse(PaymentIdempotencyRecord.isValidKey("k".repeat(129)));

        // Failure taxonomy classification for OPF-151 codes
        assertEquals(PaymentBindingFailureCategory.CONCURRENCY_CONFLICT,
                PaymentBindingFailureCategory.classify("IDEMPOTENCY_IN_PROGRESS"));
        assertEquals(409, PaymentBindingFailureCategory.CONCURRENCY_CONFLICT.httpStatus());
        assertTrue(PaymentBindingFailureCategory.CONCURRENCY_CONFLICT.retryable());
        assertEquals(PaymentBindingFailureCategory.VALIDATION_FAILURE,
                PaymentBindingFailureCategory.classify("INVALID_IDEMPOTENCY_KEY"));
        assertEquals(PaymentBindingFailureCategory.RESOURCE_NOT_FOUND,
                PaymentBindingFailureCategory.classify("IDEMPOTENCY_RECORD_NOT_FOUND"));
        assertEquals(404, PaymentBindingFailureCategory.RESOURCE_NOT_FOUND.httpStatus());
        assertFalse(PaymentBindingFailureCategory.RESOURCE_NOT_FOUND.retryable());
        assertEquals(PaymentBindingFailureCategory.SYSTEM_FAILURE,
                PaymentBindingFailureCategory.classify("PAYMENT_IDEMPOTENCY_DISABLED"));

        PaymentIdempotencyRecord rec = new PaymentIdempotencyRecord(
                "tpp-1", "idem-1", "c-1", "pay-1", "fp-1", "AE070331234567890123456",
                new BigDecimal("100.00"), "AED", "INITIATED", "aud-1", "hash-1",
                0L, BASE_TIME, BASE_TIME.plusSeconds(60), null
        );
        assertFalse(rec.isExpiredAt(BASE_TIME));
        assertFalse(rec.isExpiredAt(BASE_TIME.plusSeconds(59)));
        assertTrue(rec.isExpiredAt(BASE_TIME.plusSeconds(60)));
        PaymentIdempotencyRecord replayed = rec.withReplayRecorded(BASE_TIME.plusSeconds(10));
        assertEquals(1L, replayed.replayCount());
        assertEquals(BASE_TIME.plusSeconds(10), replayed.lastReplayedAt());

        assertThrows(IllegalArgumentException.class, () -> new PaymentIdempotencyRecord(
                "tpp-1", "bad key", "c-1", "pay-1", "fp-1", "AE070331234567890123456",
                new BigDecimal("100.00"), "AED", "INITIATED", "aud-1", "hash-1",
                0L, BASE_TIME, BASE_TIME.plusSeconds(60), null));
        assertThrows(IllegalArgumentException.class, () -> new PaymentIdempotencyRecord(
                "tpp-1", "idem-1", "c-1", "pay-1", "fp-1", "AE070331234567890123456",
                BigDecimal.ZERO, "AED", "INITIATED", "aud-1", "hash-1",
                0L, BASE_TIME, BASE_TIME.plusSeconds(60), null));
        assertThrows(IllegalArgumentException.class, () -> new PaymentIdempotencyRecord(
                "tpp-1", "idem-1", "c-1", "pay-1", "fp-1", "AE070331234567890123456",
                new BigDecimal("100.00"), "AED", "INITIATED", "aud-1", "hash-1",
                -1L, BASE_TIME, BASE_TIME.plusSeconds(60), null));
        assertThrows(IllegalArgumentException.class, () -> new PaymentIdempotencyRecord(
                "tpp-1", "idem-1", "c-1", "pay-1", "fp-1", "AE070331234567890123456",
                new BigDecimal("100.00"), "AED", "INITIATED", "aud-1", "hash-1",
                0L, BASE_TIME, BASE_TIME, null));

        // Domain exceptions with traceparent
        PaymentIdempotencyDisabledException disEx =
                new PaymentIdempotencyDisabledException("disabled", VALID_TRACEPARENT);
        assertEquals("PAYMENT_IDEMPOTENCY_DISABLED", disEx.reasonCode());
        assertEquals(VALID_TRACEPARENT, disEx.traceparent());
        assertNull(new PaymentIdempotencyDisabledException("disabled").traceparent());

        PaymentIdempotencyRecordNotFoundException nfEx =
                new PaymentIdempotencyRecordNotFoundException("not found", VALID_TRACEPARENT);
        assertEquals("IDEMPOTENCY_RECORD_NOT_FOUND", nfEx.reasonCode());
        assertEquals(VALID_TRACEPARENT, nfEx.traceparent());
        assertNull(new PaymentIdempotencyRecordNotFoundException("not found").traceparent());

        // Adapter bounds, reservation ownership, expiry pruning, and noop port
        assertThrows(IllegalArgumentException.class, () -> new InMemoryPaymentIdempotencyAdapter(0));
        assertThrows(IllegalArgumentException.class, () -> new InMemoryPaymentIdempotencyAdapter(100_001));
        InMemoryPaymentIdempotencyAdapter adapter = new InMemoryPaymentIdempotencyAdapter();
        assertEquals(0, adapter.size());
        assertTrue(adapter.recordReplay("tpp-1", "missing", BASE_TIME).isEmpty());
        assertThrows(IllegalStateException.class, () -> adapter.commit("tpp-1", "unreserved", "res-fake", rec));

        PaymentIdempotencyPort.ReserveResult r1 = adapter.tryReserve("tpp-1", "k-own", "fp-1", BASE_TIME);
        assertEquals(PaymentIdempotencyPort.ReserveStatus.RESERVED, r1.status());
        assertThrows(IllegalStateException.class, () -> adapter.commit("tpp-1", "k-own", "wrong-token", rec));
        adapter.commit("tpp-1", "k-own", r1.reservationToken(), rec);
        // Same token re-commit is idempotent; foreign token fails closed
        adapter.commit("tpp-1", "k-own", r1.reservationToken(), rec);
        assertEquals(1, adapter.size());
        assertThrows(IllegalStateException.class, () -> adapter.commit("tpp-1", "k-own", "foreign-token", rec));

        // Expiry pruning via recordReplay, find, and tryReserve
        assertTrue(adapter.recordReplay("tpp-1", "k-own", BASE_TIME.plusSeconds(120)).isEmpty());
        assertEquals(0, adapter.size());
        PaymentIdempotencyPort.ReserveResult r2 = adapter.tryReserve("tpp-1", "k-exp2", "fp-1", BASE_TIME);
        adapter.commit("tpp-1", "k-exp2", r2.reservationToken(), rec);
        assertTrue(adapter.find("tpp-1", "k-exp2", BASE_TIME.plusSeconds(120)).isEmpty());
        assertEquals(0, adapter.size());
        PaymentIdempotencyPort.ReserveResult r3 = adapter.tryReserve("tpp-1", "k-exp3", "fp-1", BASE_TIME);
        adapter.commit("tpp-1", "k-exp3", r3.reservationToken(), rec);
        PaymentIdempotencyPort.ReserveResult r3After =
                adapter.tryReserve("tpp-1", "k-exp3", "fp-1", BASE_TIME.plusSeconds(120));
        assertEquals(PaymentIdempotencyPort.ReserveStatus.RESERVED, r3After.status());
        adapter.releaseReservation("tpp-1", "k-exp3", r3After.reservationToken());

        // Noop port
        PaymentIdempotencyPort noop = PaymentIdempotencyPort.noop();
        PaymentIdempotencyPort.ReserveResult noopRes = noop.tryReserve("tpp-1", "k1", "fp-1", BASE_TIME);
        assertEquals(PaymentIdempotencyPort.ReserveStatus.RESERVED, noopRes.status());
        assertEquals(rec, noop.commit("tpp-1", "k1", noopRes.reservationToken(), rec));
        noop.releaseReservation("tpp-1", "k1", noopRes.reservationToken());
        assertTrue(noop.recordReplay("tpp-1", "k1", BASE_TIME).isEmpty());
        assertTrue(noop.find("tpp-1", "k1", BASE_TIME).isEmpty());
        assertEquals(0, noop.size());
    }

    @Test
    void enforcesReplayConflictsInProgressLookupConsentBindingInvalidKeysAndKillSwitch() {
        Consent c1 = consentService.authorizeConsent(
                consentService.createConsent("payments", Duration.ofHours(1)).consentId());
        Consent c2 = consentService.authorizeConsent(
                consentService.createConsent("payments", Duration.ofHours(1)).consentId());

        // 1. Invalid key fails closed before repository lookup
        PaymentConsentBindingException badKey = assertThrows(PaymentConsentBindingException.class, () ->
                service.initiatePayment(new PaymentInitiationBindingRequest(
                        c1.consentId(), "bad key!@#", "AE070331234567890123456",
                        new BigDecimal("50.00"), "AED", "tpp-a", c1.consentId(), "ix-151-1", VALID_TRACEPARENT)));
        assertEquals("INVALID_IDEMPOTENCY_KEY", badKey.reasonCode());
        assertFalse(badKey.isConflict());

        // 2. Initial payment + canonical replay (100.00 vs 100.0, AED vs aed)
        PaymentInitiationReceipt r1 = service.initiatePayment(new PaymentInitiationBindingRequest(
                c1.consentId(), "idem-151-1", "AE070331234567890123456",
                new BigDecimal("100.00"), "AED", "tpp-a", c1.consentId(), "ix-151-2", VALID_TRACEPARENT));
        PaymentInitiationReceipt r2 = service.initiatePayment(new PaymentInitiationBindingRequest(
                c1.consentId(), "idem-151-1", "AE070331234567890123456",
                new BigDecimal("100.0"), "aed", "tpp-a", c1.consentId(), "ix-151-3", VALID_TRACEPARENT));
        assertFalse(r1.idempotentReplay());
        assertTrue(r2.idempotentReplay());
        assertEquals(r1.paymentId(), r2.paymentId());

        // 3. Payload conflict (tampered amount) -> 409 IDEMPOTENCY_PAYLOAD_CONFLICT
        PaymentConsentBindingException conflict = assertThrows(PaymentConsentBindingException.class, () ->
                service.initiatePayment(new PaymentInitiationBindingRequest(
                        c1.consentId(), "idem-151-1", "AE070331234567890123456",
                        new BigDecimal("101.00"), "AED", "tpp-a", c1.consentId(), "ix-151-4", VALID_TRACEPARENT)));
        assertEquals("IDEMPOTENCY_PAYLOAD_CONFLICT", conflict.reasonCode());
        assertTrue(conflict.isConflict());
        assertFalse(conflict.retryable());

        // 4. Lookup: owner succeeds, cross-client is empty, cross-consent token fails closed CONSENT_TOKEN_MISMATCH
        PaymentIdempotencyRecord stored = service
                .getIdempotencyRecord(c1.consentId(), "idem-151-1", "tpp-a", c1.consentId())
                .orElseThrow();
        assertEquals(1L, stored.replayCount());
        assertEquals(r1.paymentId(), stored.paymentId());
        assertTrue(service.getIdempotencyRecord(c1.consentId(), "idem-151-1", "tpp-b", c1.consentId()).isEmpty());
        assertEquals("CONSENT_TOKEN_MISMATCH", assertThrows(PaymentConsentBindingException.class, () ->
                service.getIdempotencyRecord(c1.consentId(), "idem-151-1", "tpp-a", c2.consentId())).reasonCode());
        assertEquals("INVALID_IDEMPOTENCY_KEY", assertThrows(PaymentConsentBindingException.class, () ->
                service.getIdempotencyRecord(c1.consentId(), "bad key!", "tpp-a", c1.consentId())).reasonCode());
        assertEquals("INVALID_PAYMENT_REQUEST", assertThrows(PaymentConsentBindingException.class, () ->
                service.getIdempotencyRecord(c1.consentId(), "idem-151-1", "   ", c1.consentId())).reasonCode());

        // 5. In-progress reservation conflict -> 409 IDEMPOTENCY_IN_PROGRESS (retryable=true)
        PaymentInitiationBindingRequest inFlightReq = new PaymentInitiationBindingRequest(
                c2.consentId(), "idem-151-ip", "AE070331234567890123456",
                new BigDecimal("75.00"), "AED", "tpp-a", c2.consentId(), "ix-151-5", VALID_TRACEPARENT);
        PaymentIdempotencyPort.ReserveResult held =
                idempotencyAdapter.tryReserve("tpp-a", "idem-151-ip", inFlightReq.payloadFingerprint(), BASE_TIME);
        PaymentConsentBindingException ipEx = assertThrows(PaymentConsentBindingException.class, () ->
                service.initiatePayment(inFlightReq));
        assertEquals("IDEMPOTENCY_IN_PROGRESS", ipEx.reasonCode());
        assertTrue(ipEx.isConflict());
        assertTrue(ipEx.retryable());
        assertEquals(PaymentBindingFailureCategory.CONCURRENCY_CONFLICT, ipEx.failureCategory());

        // Different payload while in-flight -> 409 IDEMPOTENCY_PAYLOAD_CONFLICT
        PaymentConsentBindingException ipDiffEx = assertThrows(PaymentConsentBindingException.class, () ->
                service.initiatePayment(new PaymentInitiationBindingRequest(
                        c2.consentId(), "idem-151-ip", "AE070331234567890123456",
                        new BigDecimal("99.00"), "AED", "tpp-a", c2.consentId(), "ix-151-6", VALID_TRACEPARENT)));
        assertEquals("IDEMPOTENCY_PAYLOAD_CONFLICT", ipDiffEx.reasonCode());
        idempotencyAdapter.releaseReservation("tpp-a", "idem-151-ip", held.reservationToken());

        // 6. Kill switch disabled -> 503 PAYMENT_IDEMPOTENCY_DISABLED with traceparent preserved
        PaymentInitiationConsentBindingService disabledService = new PaymentInitiationConsentBindingService(
                consentRepository, bindingAdapter, auditAdapter, observabilityAdapter, idempotencyAdapter,
                Clock.fixed(BASE_TIME, ZoneOffset.UTC), true, 50, 0.50d, 4, false, Duration.ofMinutes(30));
        PaymentIdempotencyDisabledException disInit = assertThrows(PaymentIdempotencyDisabledException.class, () ->
                disabledService.initiatePayment(inFlightReq));
        assertEquals(VALID_TRACEPARENT, disInit.traceparent());
        PaymentIdempotencyDisabledException disLookup = assertThrows(PaymentIdempotencyDisabledException.class, () ->
                disabledService.getIdempotencyRecord(
                        c1.consentId(), "idem-151-1", "tpp-a", c1.consentId(), "ix-151-7", VALID_TRACEPARENT));
        assertEquals(VALID_TRACEPARENT, disLookup.traceparent());

        // 7. Invalid constructor TTL fails fast
        assertThrows(IllegalArgumentException.class, () -> new PaymentInitiationConsentBindingService(
                consentRepository, bindingAdapter, auditAdapter, observabilityAdapter, idempotencyAdapter,
                Clock.fixed(BASE_TIME, ZoneOffset.UTC), true, 50, 0.50d, 4, true, Duration.ZERO));
        assertThrows(IllegalArgumentException.class, () -> new PaymentInitiationConsentBindingService(
                consentRepository, bindingAdapter, auditAdapter, observabilityAdapter, idempotencyAdapter,
                Clock.fixed(BASE_TIME, ZoneOffset.UTC), true, 50, 0.50d, 4, true, Duration.ofSeconds(-1)));
    }

    @Test
    void enforcesBoundedLruConcurrentRetriesIoBudgetAndTwelveFactorConfig() throws Exception {
        AtomicInteger repoReads = new AtomicInteger();
        ConsentRepositoryPort countingRepo = new ConsentRepositoryPort() {
            @Override
            public Consent save(Consent c) {
                return consentRepository.save(c);
            }

            @Override
            public Optional<Consent> findById(String consentId) {
                repoReads.incrementAndGet();
                return consentRepository.findById(consentId);
            }

            @Override
            public boolean compareAndSet(Consent updated, long expectedVersion) {
                return consentRepository.compareAndSet(updated, expectedVersion);
            }
        };
        InMemoryPaymentIdempotencyAdapter boundedAdapter = new InMemoryPaymentIdempotencyAdapter(16);
        PaymentInitiationConsentBindingService boundedService = new PaymentInitiationConsentBindingService(
                countingRepo,
                bindingAdapter,
                new InMemoryPaymentConsentBindingAuditAdapter(),
                new InMemoryPaymentBindingObservabilityAdapter(),
                boundedAdapter,
                Clock.fixed(BASE_TIME, ZoneOffset.UTC),
                true,
                20,
                0.90d,
                4,
                true,
                Duration.ofSeconds(120)
        );

        List<Consent> consents = new ArrayList<>();
        for (int i = 0; i < 32; i++) {
            consents.add(consentService.authorizeConsent(
                    consentService.createConsent("payments", Duration.ofHours(2)).consentId()));
        }
        Consent concurrentConsent = consentService.authorizeConsent(
                consentService.createConsent("payments", Duration.ofHours(2)).consentId());

        long startNanos = System.nanoTime();
        for (int i = 0; i < 32; i++) {
            Consent c = consents.get(i);
            boundedService.initiatePayment(new PaymentInitiationBindingRequest(
                    c.consentId(), "idem-lru-" + i, "AE070331234567890123456",
                    new BigDecimal("20.00"), "AED", "tpp-io-151", c.consentId(), "ix-lru-" + i, VALID_TRACEPARENT));
        }
        assertEquals(16, boundedAdapter.size());
        assertTrue(boundedAdapter.find("tpp-io-151", "idem-lru-0", BASE_TIME).isEmpty());
        assertTrue(boundedAdapter.find("tpp-io-151", "idem-lru-31", BASE_TIME).isPresent());

        int threads = 24;
        CountDownLatch gate = new CountDownLatch(1);
        List<Future<PaymentInitiationReceipt>> futures = new ArrayList<>();
        try (ExecutorService pool = Executors.newVirtualThreadPerTaskExecutor()) {
            for (int i = 0; i < threads; i++) {
                final String ix = "ix-conc-151-" + i;
                futures.add(pool.submit(() -> {
                    gate.await();
                    return boundedService.initiatePayment(new PaymentInitiationBindingRequest(
                            concurrentConsent.consentId(), "idem-conc-pay-1", "AE070331234567890123456",
                            new BigDecimal("42.00"), "AED", "tpp-io-151", concurrentConsent.consentId(), ix, VALID_TRACEPARENT));
                }));
            }
            gate.countDown();
            int fresh = 0;
            int replayed = 0;
            for (Future<PaymentInitiationReceipt> f : futures) {
                if (f.get().idempotentReplay()) {
                    replayed++;
                } else {
                    fresh++;
                }
            }
            assertEquals(1, fresh);
            assertEquals(threads - 1, replayed);
        }
        long elapsedMs = (System.nanoTime() - startNanos) / 1_000_000L;
        assertTrue(boundedAdapter.size() <= 16);
        assertTrue(repoReads.get() <= 32 + 1, "Expected <= 33 repo reads (0 on replays), got " + repoReads.get());
        assertTrue(elapsedMs <= 500L, "Burst exceeded 500 ms budget: " + elapsedMs + " ms");

        // Static zero-filesystem-scan verification
        for (String rel : List.of(
                "src/main/java/com/xbank/opf/party/application/service/PaymentInitiationConsentBindingService.java",
                "src/main/java/com/xbank/opf/party/infrastructure/adapter/in/web/PaymentInitiationBindingController.java",
                "src/main/java/com/xbank/opf/party/infrastructure/adapter/out/persistence/InMemoryPaymentIdempotencyAdapter.java"
        )) {
            String src = Files.readString(Path.of(rel), StandardCharsets.UTF_8);
            assertFalse(src.contains("Files.walk"));
            assertFalse(src.contains("Files.list"));
            assertFalse(src.contains("java.io.File"));
        }

        // Twelve-Factor config validation for opf.payment-binding-idempotency.*
        new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(ValidationAutoConfiguration.class))
                .withUserConfiguration(PropsConfig.class)
                .withPropertyValues(
                        "opf.payment-binding-idempotency.max-entries=0",
                        "opf.payment-binding-idempotency.ttl-seconds=0"
                )
                .run(ctx -> {
                    assertNotNull(ctx.getStartupFailure());
                    Throwable root = ctx.getStartupFailure();
                    while (root.getCause() != null) {
                        root = root.getCause();
                    }
                    assertTrue(root instanceof BindValidationException);
                });

        new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(ValidationAutoConfiguration.class))
                .withUserConfiguration(PropsConfig.class)
                .withPropertyValues(
                        "opf.payment-binding-idempotency.enabled=true",
                        "opf.payment-binding-idempotency.max-entries=512",
                        "opf.payment-binding-idempotency.ttl-seconds=7200"
                )
                .run(ctx -> {
                    assertNull(ctx.getStartupFailure());
                    PartyModuleProperties props = ctx.getBean(PartyModuleProperties.class);
                    assertTrue(props.getPaymentBindingIdempotency().isEnabled());
                    assertEquals(512, props.getPaymentBindingIdempotency().getMaxEntries());
                    assertEquals(7200L, props.getPaymentBindingIdempotency().getTtlSeconds());

                    PartyCapacityConfig capacityConfig = new PartyCapacityConfig();
                    PaymentIdempotencyPort port = capacityConfig.paymentIdempotencyPort(props);
                    BindPaymentInitiationConsentUseCase wired = capacityConfig.bindPaymentInitiationConsentUseCase(
                            consentRepository,
                            bindingAdapter,
                            auditAdapter,
                            new InMemoryPaymentBindingObservabilityAdapter(),
                            port,
                            props
                    );
                    assertEquals(PaymentBindingObservabilitySnapshot.HEALTH_HEALTHY,
                            wired.getObservabilityDiagnostics().healthStatus());
                    BindPaymentInitiationConsentUseCase legacyWired = capacityConfig.bindPaymentInitiationConsentUseCase(
                            consentRepository,
                            bindingAdapter,
                            auditAdapter,
                            new InMemoryPaymentBindingObservabilityAdapter(),
                            props
                    );
                    assertEquals(PaymentBindingObservabilitySnapshot.HEALTH_HEALTHY,
                            legacyWired.getObservabilityDiagnostics().healthStatus());
                });
    }

    @Configuration
    @EnableConfigurationProperties(PartyModuleProperties.class)
    static class PropsConfig {
    }
}
