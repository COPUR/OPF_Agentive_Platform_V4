package com.xbank.opf.party.infrastructure.bdd;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.xbank.opf.party.application.service.ConsentManagementService;
import com.xbank.opf.party.application.service.PaymentInitiationConsentBindingService;
import com.xbank.opf.party.domain.model.Consent;
import com.xbank.opf.party.domain.model.PaymentBindingFailureCategory;
import com.xbank.opf.party.domain.model.PaymentConsentBindingException;
import com.xbank.opf.party.domain.model.PaymentIdempotencyRecord;
import com.xbank.opf.party.domain.model.PaymentInitiationBindingRequest;
import com.xbank.opf.party.domain.model.PaymentInitiationReceipt;
import com.xbank.opf.party.domain.port.out.ConsentRepositoryPort;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryConsentRepository;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryPaymentConsentBindingAuditAdapter;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryPaymentIdempotencyAdapter;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryPaymentInitiationBindingAdapter;
import com.xbank.opf.party.infrastructure.adapter.out.telemetry.InMemoryPaymentBindingObservabilityAdapter;
import io.cucumber.java.en.Given;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;
import java.io.IOException;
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

/**
 * Executable Cucumber step definitions for OPF-151 payment initiation consent binding idempotency,
 * canonical payload conflict detection, cross-client/consent isolation, TTL expiry, and Layer 1 I/O budget gates.
 */
public class Opf151PaymentConsentIdempotencyStepDefinitions {

    private static final String VALID_TRACEPARENT = "00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01";

    private InMemoryConsentRepository consentRepository;
    private ConsentManagementService consentService;
    private InMemoryPaymentInitiationBindingAdapter bindingAdapter;
    private InMemoryPaymentConsentBindingAuditAdapter auditAdapter;
    private InMemoryPaymentBindingObservabilityAdapter observabilityAdapter;
    private InMemoryPaymentIdempotencyAdapter idempotencyAdapter;
    private AtomicInteger consentReads;
    private PaymentInitiationConsentBindingService bindingService;
    private Consent consentOne;
    private Consent consentTwo;
    private long configuredTtlSeconds;
    private Instant scenarioBaseTime;

    private PaymentInitiationReceipt firstReceipt;
    private PaymentInitiationReceipt retryReceipt;
    private int readsAfterFirst;
    private int readsAfterRetry;

    private String committedConflictKey;
    private PaymentConsentBindingException amountConflictEx;
    private PaymentConsentBindingException creditorConflictEx;

    private Optional<PaymentIdempotencyRecord> crossClientLookup;
    private PaymentConsentBindingException crossConsentLookupEx;
    private PaymentConsentBindingException replayConsumedEx;
    private Optional<PaymentIdempotencyRecord> postTtlLookup;

    private AtomicInteger ioReadCounter;
    private int ioTotalRequests;
    private long ioElapsedMillis;

    @Given("an idempotent Open Finance payment consent binding service with max entries {int} and TTL {long} seconds")
    public void givenIdempotentPaymentService(int maxEntries, long ttlSeconds) {
        configuredTtlSeconds = ttlSeconds;
        scenarioBaseTime = Instant.now();
        consentRepository = new InMemoryConsentRepository();
        consentService = new ConsentManagementService(consentRepository, 30L);
        bindingAdapter = new InMemoryPaymentInitiationBindingAdapter();
        auditAdapter = new InMemoryPaymentConsentBindingAuditAdapter();
        observabilityAdapter = new InMemoryPaymentBindingObservabilityAdapter();
        idempotencyAdapter = new InMemoryPaymentIdempotencyAdapter(maxEntries);
        consentReads = new AtomicInteger();

        ConsentRepositoryPort countingRepo = new ConsentRepositoryPort() {
            @Override
            public Consent save(Consent consent) {
                return consentRepository.save(consent);
            }

            @Override
            public Optional<Consent> findById(String consentId) {
                consentReads.incrementAndGet();
                return consentRepository.findById(consentId);
            }

            @Override
            public boolean compareAndSet(Consent updated, long expectedVersion) {
                return consentRepository.compareAndSet(updated, expectedVersion);
            }
        };

        bindingService = new PaymentInitiationConsentBindingService(
                countingRepo,
                bindingAdapter,
                auditAdapter,
                observabilityAdapter,
                idempotencyAdapter,
                Clock.fixed(scenarioBaseTime, ZoneOffset.UTC),
                true,
                50,
                0.25d,
                4,
                true,
                Duration.ofSeconds(ttlSeconds)
        );
        consentOne = consentService.authorizeConsent(
                consentService.createConsent("payments", Duration.ofHours(2)).consentId());
        consentTwo = consentService.authorizeConsent(
                consentService.createConsent("payments", Duration.ofHours(2)).consentId());
        amountConflictEx = null;
        creditorConflictEx = null;
        crossConsentLookupEx = null;
        replayConsumedEx = null;
    }

    @When("an authorised payment initiation is submitted and retried with an identical Idempotency-Key and canonical payload")
    public void whenPaymentInitiatedAndRetried() {
        consentReads.set(0);
        firstReceipt = bindingService.initiatePayment(new PaymentInitiationBindingRequest(
                consentOne.consentId(),
                "idem-151-r1",
                "AE070331234567890123456",
                new BigDecimal("250.00"),
                "AED",
                "tpp-151-alpha",
                consentOne.consentId(),
                "ix-151-r1",
                VALID_TRACEPARENT
        ));
        readsAfterFirst = consentReads.get();

        retryReceipt = bindingService.initiatePayment(new PaymentInitiationBindingRequest(
                consentOne.consentId(),
                "idem-151-r1",
                "AE070331234567890123456",
                new BigDecimal("250.0"),
                "aed",
                "tpp-151-alpha",
                consentOne.consentId(),
                "ix-151-r2",
                VALID_TRACEPARENT
        ));
        readsAfterRetry = consentReads.get();
    }

    @Then("the retry returns a deterministic idempotent replay with identical paymentId, zero duplicate consent reads, replayCount {long}, and verified SHA-256 audit integrity")
    public void thenPaymentRetryReturnsDeterministicReplay(long expectedReplayCount) {
        assertFalse(firstReceipt.idempotentReplay());
        assertTrue(retryReceipt.idempotentReplay());
        assertEquals(firstReceipt.paymentId(), retryReceipt.paymentId());
        assertEquals(1, readsAfterFirst);
        assertEquals(1, readsAfterRetry, "Idempotent replay must not re-read consent repository");
        PaymentIdempotencyRecord stored = bindingService
                .getIdempotencyRecord(consentOne.consentId(), "idem-151-r1", "tpp-151-alpha", consentOne.consentId())
                .orElseThrow();
        assertEquals(expectedReplayCount, stored.replayCount());
        assertTrue(bindingService.verifyAuditIntegrity());
    }

    @When("a client commits a payment under key {string} and reuses the same key with tampered amount or creditor")
    public void whenClientReusesPaymentKeyWithTamperedPayload(String key) {
        committedConflictKey = key;
        bindingService.initiatePayment(new PaymentInitiationBindingRequest(
                consentOne.consentId(),
                key,
                "AE070331234567890123456",
                new BigDecimal("300.00"),
                "AED",
                "tpp-151-alpha",
                consentOne.consentId(),
                "ix-151-c1",
                VALID_TRACEPARENT
        ));
        try {
            bindingService.initiatePayment(new PaymentInitiationBindingRequest(
                    consentOne.consentId(),
                    key,
                    "AE070331234567890123456",
                    new BigDecimal("301.00"),
                    "AED",
                    "tpp-151-alpha",
                    consentOne.consentId(),
                    "ix-151-c2",
                    VALID_TRACEPARENT
            ));
        } catch (PaymentConsentBindingException ex) {
            amountConflictEx = ex;
        }
        try {
            bindingService.initiatePayment(new PaymentInitiationBindingRequest(
                    consentOne.consentId(),
                    key,
                    "AE990331234567890123499",
                    new BigDecimal("300.00"),
                    "AED",
                    "tpp-151-alpha",
                    consentOne.consentId(),
                    "ix-151-c3",
                    VALID_TRACEPARENT
            ));
        } catch (PaymentConsentBindingException ex) {
            creditorConflictEx = ex;
        }
    }

    @Then("the conflicting payment reuse fails closed with {string}, category {string}, non-retryable, and zero state corruption")
    public void thenConflictingPaymentReuseFailsClosed(String expectedReason, String expectedCategory) {
        assertNotNull(amountConflictEx);
        assertEquals(expectedReason, amountConflictEx.reasonCode());
        assertTrue(amountConflictEx.isConflict());
        assertEquals(PaymentBindingFailureCategory.valueOf(expectedCategory), amountConflictEx.failureCategory());
        assertFalse(amountConflictEx.retryable());

        assertNotNull(creditorConflictEx);
        assertEquals(expectedReason, creditorConflictEx.reasonCode());
        assertTrue(creditorConflictEx.isConflict());
        assertEquals(PaymentBindingFailureCategory.valueOf(expectedCategory), creditorConflictEx.failureCategory());
        assertFalse(creditorConflictEx.retryable());

        PaymentIdempotencyRecord unchanged = idempotencyAdapter
                .find("tpp-151-alpha", committedConflictKey, scenarioBaseTime)
                .orElseThrow();
        assertEquals(new BigDecimal("300.00"), unchanged.amount());
        assertEquals("AE070331234567890123456", unchanged.creditorAccount());
        assertTrue(bindingService.verifyAuditIntegrity());
    }

    @When("another client queries the key, a mismatched consent token queries the key, a consumed consent is replayed with a fresh key, and a committed key expires past TTL")
    public void whenIsolationConsentBindingReplayAndTtlExecute() {
        bindingService.initiatePayment(new PaymentInitiationBindingRequest(
                consentOne.consentId(),
                "idem-151-iso",
                "AE070331234567890123456",
                new BigDecimal("100.00"),
                "AED",
                "tpp-151-alpha",
                consentOne.consentId(),
                "ix-151-iso-1",
                VALID_TRACEPARENT
        ));

        // 1. Cross-client lookup returns empty
        crossClientLookup = bindingService.getIdempotencyRecord(
                consentOne.consentId(), "idem-151-iso", "tpp-151-beta", consentOne.consentId());

        // 2. Same client with token bound to consentTwo cannot inspect consentOne's key
        try {
            bindingService.getIdempotencyRecord(
                    consentOne.consentId(), "idem-151-iso", "tpp-151-alpha", consentTwo.consentId());
        } catch (PaymentConsentBindingException ex) {
            crossConsentLookupEx = ex;
        }

        // 3. Replaying consumed single-use consentOne with a fresh key fails closed CONSENT_ALREADY_CONSUMED
        try {
            bindingService.initiatePayment(new PaymentInitiationBindingRequest(
                    consentOne.consentId(),
                    "idem-151-fresh-replay",
                    "AE070331234567890123456",
                    new BigDecimal("100.00"),
                    "AED",
                    "tpp-151-alpha",
                    consentOne.consentId(),
                    "ix-151-iso-2",
                    VALID_TRACEPARENT
            ));
        } catch (PaymentConsentBindingException ex) {
            replayConsumedEx = ex;
        }

        // 4. Advance clock past TTL -> committed idempotency record is pruned cleanly
        PaymentInitiationConsentBindingService afterTtlService = new PaymentInitiationConsentBindingService(
                consentRepository,
                bindingAdapter,
                auditAdapter,
                observabilityAdapter,
                idempotencyAdapter,
                Clock.fixed(scenarioBaseTime.plusSeconds(configuredTtlSeconds + 5L), ZoneOffset.UTC),
                true,
                50,
                0.25d,
                4,
                true,
                Duration.ofSeconds(configuredTtlSeconds)
        );
        postTtlLookup = afterTtlService.getIdempotencyRecord(
                consentOne.consentId(), "idem-151-iso", "tpp-151-alpha", consentOne.consentId());
    }

    @Then("cross-client lookup is empty, mismatched consent lookup fails closed with {string}, single-use replay fails with {string}, and expired key is pruned cleanly")
    public void thenIsolationConsentBindingReplayAndTtlHold(String expectedMismatchCode, String expectedConsumedCode) {
        assertTrue(crossClientLookup.isEmpty());
        assertNotNull(crossConsentLookupEx);
        assertEquals(expectedMismatchCode, crossConsentLookupEx.reasonCode());
        assertNotNull(replayConsumedEx);
        assertEquals(expectedConsumedCode, replayConsumedEx.reasonCode());
        assertTrue(postTtlLookup.isEmpty());
        assertEquals(0, idempotencyAdapter.size());
        assertTrue(bindingService.verifyAuditIntegrity());
    }

    @When("{int} unique payment initiations and {int} concurrent identical payment retries execute under the bounded repository IO probe")
    public void whenBoundedPaymentBurstExecutesUnderIoProbe(int uniquePayments, int concurrentRetries) throws Exception {
        ioReadCounter = new AtomicInteger();
        ioTotalRequests = uniquePayments + concurrentRetries;
        ConsentRepositoryPort countingRepo = new ConsentRepositoryPort() {
            @Override
            public Consent save(Consent consent) {
                return consentRepository.save(consent);
            }

            @Override
            public Optional<Consent> findById(String consentId) {
                ioReadCounter.incrementAndGet();
                return consentRepository.findById(consentId);
            }

            @Override
            public boolean compareAndSet(Consent updated, long expectedVersion) {
                return consentRepository.compareAndSet(updated, expectedVersion);
            }
        };
        bindingService = new PaymentInitiationConsentBindingService(
                countingRepo,
                bindingAdapter,
                auditAdapter,
                observabilityAdapter,
                idempotencyAdapter,
                Clock.fixed(scenarioBaseTime, ZoneOffset.UTC),
                true,
                50,
                0.90d,
                4,
                true,
                Duration.ofSeconds(configuredTtlSeconds)
        );

        List<Consent> uniqueConsents = new ArrayList<>();
        for (int i = 0; i < uniquePayments; i++) {
            uniqueConsents.add(consentService.authorizeConsent(
                    consentService.createConsent("payments", Duration.ofHours(2)).consentId()));
        }
        Consent concurrentConsent = consentService.authorizeConsent(
                consentService.createConsent("payments", Duration.ofHours(2)).consentId());

        long startNanos = System.nanoTime();
        for (int i = 0; i < uniquePayments; i++) {
            Consent c = uniqueConsents.get(i);
            PaymentInitiationReceipt receipt = bindingService.initiatePayment(new PaymentInitiationBindingRequest(
                    c.consentId(),
                    "idem-151-u-" + i,
                    "AE070331234567890123456",
                    new BigDecimal("10.00"),
                    "AED",
                    "tpp-151-io",
                    c.consentId(),
                    "ix-151-u-" + i,
                    VALID_TRACEPARENT
            ));
            assertFalse(receipt.idempotentReplay());
        }

        CountDownLatch gate = new CountDownLatch(1);
        List<Future<PaymentInitiationReceipt>> futures = new ArrayList<>();
        try (ExecutorService pool = Executors.newVirtualThreadPerTaskExecutor()) {
            for (int i = 0; i < concurrentRetries; i++) {
                final String ix = "ix-151-conc-" + i;
                futures.add(pool.submit(() -> {
                    gate.await();
                    return bindingService.initiatePayment(new PaymentInitiationBindingRequest(
                            concurrentConsent.consentId(),
                            "idem-151-conc-1",
                            "AE070331234567890123456",
                            new BigDecimal("50.00"),
                            "AED",
                            "tpp-151-io",
                            concurrentConsent.consentId(),
                            ix,
                            VALID_TRACEPARENT
                    ));
                }));
            }
            gate.countDown();
            int fresh = 0;
            int replayed = 0;
            String paymentId = null;
            for (Future<PaymentInitiationReceipt> f : futures) {
                PaymentInitiationReceipt r = f.get();
                if (paymentId == null) {
                    paymentId = r.paymentId();
                } else {
                    assertEquals(paymentId, r.paymentId());
                }
                if (r.idempotentReplay()) {
                    replayed++;
                } else {
                    fresh++;
                }
            }
            assertEquals(1, fresh, "Exactly one concurrent payment retry must bind");
            assertEquals(concurrentRetries - 1, replayed, "All other concurrent retries must replay");
        }
        ioElapsedMillis = (System.nanoTime() - startNanos) / 1_000_000L;
    }

    @Then("retained payment idempotency entries remain capped at {int}, repository reads stay at most {int} per request with zero filesystem scans, and payment burst completes within {long} ms")
    public void thenBoundedPaymentLruAndIoBudgetHold(int maxEntries, int maxReadsPerRequest, long maxLatencyMs) throws IOException {
        assertTrue(idempotencyAdapter.size() <= maxEntries,
                "Expected <= " + maxEntries + " retained entries, got " + idempotencyAdapter.size());
        assertTrue(ioReadCounter.get() <= ioTotalRequests * maxReadsPerRequest,
                "Expected <= " + (ioTotalRequests * maxReadsPerRequest) + " reads, got " + ioReadCounter.get());
        assertTrue(ioElapsedMillis <= maxLatencyMs,
                "Expected burst <= " + maxLatencyMs + " ms, got " + ioElapsedMillis + " ms");

        for (String rel : List.of(
                "src/main/java/com/xbank/opf/party/application/service/PaymentInitiationConsentBindingService.java",
                "src/main/java/com/xbank/opf/party/infrastructure/adapter/in/web/PaymentInitiationBindingController.java",
                "src/main/java/com/xbank/opf/party/infrastructure/adapter/out/persistence/InMemoryPaymentIdempotencyAdapter.java"
        )) {
            Path srcPath = Path.of(rel);
            assertTrue(Files.isRegularFile(srcPath), "Missing source file: " + rel);
            String body = Files.readString(srcPath, StandardCharsets.UTF_8);
            assertFalse(body.contains("Files.walk"), rel + " must not contain Files.walk");
            assertFalse(body.contains("Files.list"), rel + " must not contain Files.list");
            assertFalse(body.contains("java.io.File"), rel + " must not contain java.io.File");
        }
    }
}
