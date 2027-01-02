package com.xbank.opf.party.infrastructure.bdd;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.xbank.opf.party.application.service.ConsentManagementService;
import com.xbank.opf.party.application.service.PaymentInitiationConsentBindingService;
import com.xbank.opf.party.domain.model.Consent;
import com.xbank.opf.party.domain.model.PaymentAuditQueryDisabledException;
import com.xbank.opf.party.domain.model.PaymentBindingAuditPage;
import com.xbank.opf.party.domain.model.PaymentBindingAuditQuery;
import com.xbank.opf.party.domain.model.PaymentBindingAuditVerificationReport;
import com.xbank.opf.party.domain.model.PaymentConsentBindingAuditRecord;
import com.xbank.opf.party.domain.model.PaymentConsentBindingException;
import com.xbank.opf.party.domain.model.PaymentInitiationBindingRequest;
import com.xbank.opf.party.domain.port.out.ConsentRepositoryPort;
import com.xbank.opf.party.domain.port.out.PaymentConsentBindingAuditPort;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryConsentRepository;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryPaymentConsentBindingAuditAdapter;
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
 * Executable Cucumber step definitions for OPF-153 payment initiation consent binding audit trail:
 * anchored bounded retention, tamper-pinpointing verification, filtered cursor pagination, kill
 * switch, and Layer 1 I/O budget gates.
 */
public class Opf153PaymentConsentAuditStepDefinitions {

    private static final String VALID_TRACEPARENT = "00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01";

    private InMemoryConsentRepository consentRepository;
    private ConsentManagementService consentService;
    private InMemoryPaymentInitiationBindingAdapter bindingAdapter;
    private InMemoryPaymentConsentBindingAuditAdapter auditAdapter;
    private PaymentInitiationConsentBindingService bindingService;
    private Consent consentOne;
    private int configuredMaxQueryItems;
    private Instant scenarioBaseTime;

    private PaymentBindingAuditVerificationReport verificationReport;
    private PaymentBindingAuditPage replayPage1;
    private PaymentBindingAuditPage replayPage2;
    private PaymentBindingAuditPage keyFilteredPage;
    private IllegalArgumentException outOfBoundsQueryEx;
    private PaymentAuditQueryDisabledException queryDisabledEx;
    private int auditSizeBeforeDisabledWrite;
    private int auditSizeAfterDisabledWrite;

    private AtomicInteger repoReadsDuringQueries;
    private long ioElapsedMillis;

    @Given("a payment consent binding audit trail service with max retained entries {int} and max query items {int}")
    public void givenPaymentAuditService(int maxEntries, int maxQueryItems) {
        configuredMaxQueryItems = maxQueryItems;
        scenarioBaseTime = Instant.now();
        consentRepository = new InMemoryConsentRepository();
        consentService = new ConsentManagementService(consentRepository, 30L);
        bindingAdapter = new InMemoryPaymentInitiationBindingAdapter();
        auditAdapter = new InMemoryPaymentConsentBindingAuditAdapter(maxEntries);
        bindingService = new PaymentInitiationConsentBindingService(
                consentRepository,
                bindingAdapter,
                auditAdapter,
                new InMemoryPaymentBindingObservabilityAdapter(),
                Clock.fixed(scenarioBaseTime, ZoneOffset.UTC),
                true,
                50,
                0.25d,
                4,
                true,
                maxQueryItems
        );
        consentOne = consentService.authorizeConsent(
                consentService.createConsent("payments", Duration.ofHours(2)).consentId());
        verificationReport = null;
        outOfBoundsQueryEx = null;
        queryDisabledEx = null;
    }

    @When("{int} payment consent binding transitions execute across granted, replay, and denied outcomes")
    public void whenPaymentTransitionsExecuteAcrossOutcomes(int count) {
        // 1st GRANTED, remaining alternate IDEMPOTENT_REPLAY and DENIED
        bindingService.initiatePayment(new PaymentInitiationBindingRequest(
                consentOne.consentId(), "idem-153-hc-0", "AE070331234567890123456",
                new BigDecimal("50.00"), "AED", "tpp-153-a", consentOne.consentId(), "ix-153-hc-1", VALID_TRACEPARENT));
        for (int i = 2; i <= count; i++) {
            if (i % 2 == 0) {
                bindingService.initiatePayment(new PaymentInitiationBindingRequest(
                        consentOne.consentId(), "idem-153-hc-0", "AE070331234567890123456",
                        new BigDecimal("50.00"), "AED", "tpp-153-a", consentOne.consentId(), "ix-153-hc-" + i, VALID_TRACEPARENT));
            } else {
                try {
                    bindingService.initiatePayment(new PaymentInitiationBindingRequest(
                            consentOne.consentId(), "idem-153-hc-deny-" + i, "AE070331234567890123456",
                            new BigDecimal("50.00"), "AED", "tpp-153-a", consentOne.consentId(), "ix-153-hc-" + i, VALID_TRACEPARENT));
                } catch (PaymentConsentBindingException ignored) {
                    // Expected fail-closed replay denial recorded to audit chain.
                }
            }
        }
        verificationReport = bindingService.verifyAuditTrail(consentOne.consentId(), VALID_TRACEPARENT);
    }

    @Then("retained payment audit entries remain capped at {int}, anchor sequence advances past evicted entries, and cryptographic verification passes with head sequence {long}")
    public void thenAnchoredPaymentRetentionPreservesHashChain(int maxRetained, long expectedHeadSequence) {
        assertEquals(maxRetained, auditAdapter.retainedSize());
        assertNotNull(verificationReport);
        assertTrue(verificationReport.chainVerified());
        assertEquals(maxRetained, verificationReport.totalEntriesVerified());
        assertEquals(expectedHeadSequence, verificationReport.headSequence());
        assertTrue(verificationReport.anchorSequence() > 0L);
        assertNotEquals(PaymentConsentBindingAuditRecord.GENESIS_HASH, verificationReport.anchorPreviousHash());
        assertNull(verificationReport.firstBrokenSequence());
    }

    @Given("a tampered payment consent binding audit chain where entry sequence {long} has a mutated reasonCode")
    public void givenTamperedPaymentAuditChain(long tamperedSeq) {
        scenarioBaseTime = Instant.now();
        consentRepository = new InMemoryConsentRepository();
        consentService = new ConsentManagementService(consentRepository, 30L);
        consentOne = consentService.authorizeConsent(
                consentService.createConsent("payments", Duration.ofHours(2)).consentId());

        PaymentConsentBindingAuditRecord e1 = PaymentConsentBindingAuditRecord.create(
                1L, "aud-p1", consentOne.consentId(), "pay-1", "idem-1", "tpp-153", "ix-1",
                PaymentConsentBindingAuditRecord.Outcome.GRANTED, "AUTHORISED", "CONSUMED",
                "PAYMENT_CONSENT_BOUND", "fp-1", PaymentConsentBindingAuditRecord.GENESIS_HASH, scenarioBaseTime);
        PaymentConsentBindingAuditRecord e2Valid = PaymentConsentBindingAuditRecord.create(
                2L, "aud-p2", consentOne.consentId(), "pay-1", "idem-1", "tpp-153", "ix-2",
                PaymentConsentBindingAuditRecord.Outcome.IDEMPOTENT_REPLAY, "CONSUMED", "CONSUMED",
                "IDEMPOTENT_REPLAY_RETURNED", "fp-1", e1.entryHash(), scenarioBaseTime.plusSeconds(1));
        PaymentConsentBindingAuditRecord e2Tampered = new PaymentConsentBindingAuditRecord(
                tamperedSeq, e2Valid.auditId(), e2Valid.consentId(), e2Valid.paymentId(), e2Valid.idempotencyKey(),
                e2Valid.clientId(), e2Valid.interactionId(), e2Valid.outcome(), e2Valid.fromState(),
                e2Valid.toState(), "TAMPERED_REASON", e2Valid.payloadFingerprint(),
                e2Valid.previousHash(), e2Valid.entryHash(), e2Valid.recordedAt());
        PaymentConsentBindingAuditRecord e3 = PaymentConsentBindingAuditRecord.create(
                3L, "aud-p3", consentOne.consentId(), null, "idem-2", "tpp-153", "ix-3",
                PaymentConsentBindingAuditRecord.Outcome.DENIED, "CONSUMED", "CONSUMED",
                "CONSENT_ALREADY_CONSUMED", "fp-1", e2Valid.entryHash(), scenarioBaseTime.plusSeconds(2));
        List<PaymentConsentBindingAuditRecord> entries = List.of(e1, e2Tampered, e3);

        PaymentConsentBindingAuditPort tamperedPort = new PaymentConsentBindingAuditPort() {
            @Override
            public PaymentConsentBindingAuditRecord append(
                    String auditId, String consentId, String paymentId, String idempotencyKey,
                    String clientId, String interactionId, PaymentConsentBindingAuditRecord.Outcome outcome,
                    String fromState, String toState, String reasonCode, String payloadFingerprint, Instant recordedAt
            ) {
                return e3;
            }

            @Override
            public PaymentConsentBindingAuditRecord record(PaymentConsentBindingAuditRecord entry) {
                return entry;
            }

            @Override
            public List<PaymentConsentBindingAuditRecord> findByConsentId(String consentId) {
                return entries;
            }

            @Override
            public List<PaymentConsentBindingAuditRecord> findByIdempotencyKey(String idempotencyKey) {
                return entries;
            }

            @Override
            public List<PaymentConsentBindingAuditRecord> findAll() {
                return entries;
            }

            @Override
            public boolean verifyChainIntegrity() {
                return verifyIntegrityReport(null, scenarioBaseTime).chainVerified();
            }
        };

        bindingService = new PaymentInitiationConsentBindingService(
                consentRepository,
                new InMemoryPaymentInitiationBindingAdapter(),
                tamperedPort,
                new InMemoryPaymentBindingObservabilityAdapter(),
                Clock.fixed(scenarioBaseTime.plusSeconds(5), ZoneOffset.UTC),
                true,
                50,
                0.25d,
                4,
                true,
                50
        );
    }

    @When("the payment cryptographic audit trail verification report is requested for the consent")
    public void whenPaymentVerificationReportRequested() {
        verificationReport = bindingService.verifyAuditTrail(consentOne.consentId(), VALID_TRACEPARENT);
    }

    @Then("payment audit verification fails closed with chainVerified false, firstBrokenSequence {long}, and explicit integrity failure detail")
    public void thenPaymentVerificationPinpointsTamper(long expectedBrokenSeq) {
        assertNotNull(verificationReport);
        assertFalse(verificationReport.chainVerified());
        assertEquals(expectedBrokenSeq, verificationReport.firstBrokenSequence());
        assertFalse(verificationReport.failureDetail().isBlank());
    }

    @When("granted, replay, and denied payment transitions are queried by outcome, idempotencyKey, and cursor afterSequence and when the payment audit query kill switch is disabled")
    public void whenBoundedPaymentAuditQueriesAndKillSwitchExecute() {
        bindingService.initiatePayment(new PaymentInitiationBindingRequest(
                consentOne.consentId(), "idem-153-q1", "AE070331234567890123456",
                new BigDecimal("40.00"), "AED", "tpp-153-q", consentOne.consentId(), "ix-153-q-g", VALID_TRACEPARENT));
        for (int i = 1; i <= 5; i++) {
            bindingService.initiatePayment(new PaymentInitiationBindingRequest(
                    consentOne.consentId(), "idem-153-q1", "AE070331234567890123456",
                    new BigDecimal("40.00"), "AED", "tpp-153-q", consentOne.consentId(), "ix-153-q-r" + i, VALID_TRACEPARENT));
        }
        try {
            bindingService.initiatePayment(new PaymentInitiationBindingRequest(
                    consentOne.consentId(), "idem-153-q-deny", "AE070331234567890123456",
                    new BigDecimal("40.00"), "AED", "tpp-153-q", consentOne.consentId(), "ix-153-q-d1", VALID_TRACEPARENT));
        } catch (PaymentConsentBindingException ignored) {
            // Expected denied entry.
        }

        replayPage1 = bindingService.queryAuditTrail(
                new PaymentBindingAuditQuery(
                        consentOne.consentId(), PaymentConsentBindingAuditRecord.Outcome.IDEMPOTENT_REPLAY,
                        null, null, null, 3),
                VALID_TRACEPARENT);
        long cursor = replayPage1.entries().get(replayPage1.entries().size() - 1).sequence();
        replayPage2 = bindingService.queryAuditTrail(
                new PaymentBindingAuditQuery(
                        consentOne.consentId(), PaymentConsentBindingAuditRecord.Outcome.IDEMPOTENT_REPLAY,
                        null, null, cursor, 3),
                VALID_TRACEPARENT);
        keyFilteredPage = bindingService.queryAuditTrail(
                new PaymentBindingAuditQuery(
                        consentOne.consentId(), null, "idem-153-q-deny", "ix-153-q-d1", null, 3),
                VALID_TRACEPARENT);

        try {
            bindingService.queryAuditTrail(
                    new PaymentBindingAuditQuery(
                            consentOne.consentId(), null, null, null, null, configuredMaxQueryItems + 1),
                    VALID_TRACEPARENT);
        } catch (IllegalArgumentException ex) {
            outOfBoundsQueryEx = ex;
        }

        PaymentInitiationConsentBindingService disabledQueryService = new PaymentInitiationConsentBindingService(
                consentRepository,
                bindingAdapter,
                auditAdapter,
                new InMemoryPaymentBindingObservabilityAdapter(),
                Clock.fixed(scenarioBaseTime, ZoneOffset.UTC),
                true,
                50,
                0.25d,
                4,
                false,
                configuredMaxQueryItems
        );
        auditSizeBeforeDisabledWrite = auditAdapter.retainedSize();
        disabledQueryService.initiatePayment(new PaymentInitiationBindingRequest(
                consentOne.consentId(), "idem-153-q1", "AE070331234567890123456",
                new BigDecimal("40.00"), "AED", "tpp-153-q", consentOne.consentId(), "ix-153-q-write-dis", VALID_TRACEPARENT));
        auditSizeAfterDisabledWrite = auditAdapter.retainedSize();
        try {
            disabledQueryService.queryAuditTrail(
                    new PaymentBindingAuditQuery(consentOne.consentId(), null, null, null, null, 2),
                    VALID_TRACEPARENT);
        } catch (PaymentAuditQueryDisabledException ex) {
            queryDisabledEx = ex;
        }
    }

    @Then("payment audit pages respect cursor order and truncation flags, out-of-bounds limits fail closed, and payment audit writes continue unbroken while queries return disabled")
    public void thenBoundedPaymentAuditQueriesAndKillSwitchHold() {
        assertEquals(3, replayPage1.entries().size());
        assertEquals(5, replayPage1.totalMatching());
        assertTrue(replayPage1.truncated());

        assertEquals(2, replayPage2.entries().size());
        assertFalse(replayPage2.truncated());
        assertTrue(replayPage2.entries().get(0).sequence() > replayPage1.entries().get(2).sequence());

        assertEquals(1, keyFilteredPage.entries().size());
        assertEquals(PaymentConsentBindingAuditRecord.Outcome.DENIED,
                keyFilteredPage.entries().get(0).outcome());

        assertNotNull(outOfBoundsQueryEx);
        assertEquals(auditSizeBeforeDisabledWrite + 1, auditSizeAfterDisabledWrite);
        assertNotNull(queryDisabledEx);
        assertEquals("PAYMENT_AUDIT_QUERY_DISABLED", queryDisabledEx.reasonCode());
        assertTrue(auditAdapter.verifyChainIntegrity());
    }

    @When("{int} payment binding transitions and {int} concurrent filtered payment audit queries and verifications execute under the bounded repository IO probe")
    public void whenBoundedPaymentAuditBurstExecutesUnderIoProbe(int transitions, int concurrentQueries) throws Exception {
        AtomicInteger repoReads = new AtomicInteger();
        ConsentRepositoryPort countingRepo = new ConsentRepositoryPort() {
            @Override
            public Consent save(Consent consent) {
                return consentRepository.save(consent);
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
        bindingService = new PaymentInitiationConsentBindingService(
                countingRepo,
                bindingAdapter,
                auditAdapter,
                new InMemoryPaymentBindingObservabilityAdapter(),
                Clock.fixed(scenarioBaseTime, ZoneOffset.UTC),
                true,
                50,
                0.90d,
                4,
                true,
                configuredMaxQueryItems
        );

        long startNanos = System.nanoTime();
        for (int i = 0; i < transitions; i++) {
            bindingService.initiatePayment(new PaymentInitiationBindingRequest(
                    consentOne.consentId(), "idem-153-io-shared", "AE070331234567890123456",
                    new BigDecimal("25.00"), "AED", "tpp-153-io", consentOne.consentId(), "ix-153-io-" + i, VALID_TRACEPARENT));
        }
        int readsBeforeQueries = repoReads.get();

        CountDownLatch gate = new CountDownLatch(1);
        List<Future<Boolean>> futures = new ArrayList<>();
        try (ExecutorService pool = Executors.newVirtualThreadPerTaskExecutor()) {
            for (int i = 0; i < concurrentQueries; i++) {
                final boolean doVerify = (i % 2 == 0);
                futures.add(pool.submit(() -> {
                    gate.await();
                    if (doVerify) {
                        return bindingService.verifyAuditTrail(consentOne.consentId(), VALID_TRACEPARENT).chainVerified();
                    }
                    PaymentBindingAuditPage page = bindingService.queryAuditTrail(
                            new PaymentBindingAuditQuery(
                                    consentOne.consentId(), null, "idem-153-io-shared", null, null, 10),
                            VALID_TRACEPARENT);
                    return page.chainVerified() && !page.entries().isEmpty();
                }));
            }
            gate.countDown();
            for (Future<Boolean> f : futures) {
                assertTrue(f.get());
            }
        }
        repoReadsDuringQueries = new AtomicInteger(repoReads.get() - readsBeforeQueries);
        ioElapsedMillis = (System.nanoTime() - startNanos) / 1_000_000L;
    }

    @Then("retained payment audit entries remain capped at {int}, payment audit queries execute with zero consent repository reads and zero filesystem scans, and payment audit burst completes within {long} ms")
    public void thenPaymentAuditIoBudgetHolds(int maxEntries, long maxLatencyMs) throws IOException {
        assertTrue(auditAdapter.retainedSize() <= maxEntries,
                "Expected <= " + maxEntries + " retained entries, got " + auditAdapter.retainedSize());
        assertEquals(0, repoReadsDuringQueries.get(),
                "Payment audit queries and verifications must perform 0 consent repository reads");
        assertTrue(ioElapsedMillis <= maxLatencyMs,
                "Payment audit burst exceeded " + maxLatencyMs + " ms budget: " + ioElapsedMillis + " ms");

        for (String rel : List.of(
                "src/main/java/com/xbank/opf/party/application/service/PaymentInitiationConsentBindingService.java",
                "src/main/java/com/xbank/opf/party/infrastructure/adapter/in/web/PaymentInitiationBindingController.java",
                "src/main/java/com/xbank/opf/party/infrastructure/adapter/out/persistence/InMemoryPaymentConsentBindingAuditAdapter.java"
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
