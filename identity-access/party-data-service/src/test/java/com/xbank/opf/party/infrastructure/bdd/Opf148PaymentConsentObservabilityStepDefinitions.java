package com.xbank.opf.party.infrastructure.bdd;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.xbank.opf.party.application.service.ConsentManagementService;
import com.xbank.opf.party.application.service.PaymentInitiationConsentBindingService;
import com.xbank.opf.party.domain.model.Consent;
import com.xbank.opf.party.domain.model.PaymentBindingFailureCategory;
import com.xbank.opf.party.domain.model.PaymentBindingObservabilitySnapshot;
import com.xbank.opf.party.domain.model.PaymentBindingTelemetryEvent;
import com.xbank.opf.party.domain.model.PaymentConsentBindingException;
import com.xbank.opf.party.domain.model.PaymentInitiationBindingRequest;
import com.xbank.opf.party.domain.model.PaymentInitiationReceipt;
import com.xbank.opf.party.domain.port.out.ConsentRepositoryPort;
import com.xbank.opf.party.domain.port.out.PaymentBindingObservabilityPort;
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
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Domain-specific executable Cucumber step definitions for OPF-148 payment initiation consent binding
 * observability, failure classification, W3C traceparent correlation, telemetry sink isolation, and I/O budget gates.
 */
public class Opf148PaymentConsentObservabilityStepDefinitions {

    private InMemoryConsentRepository consentRepository;
    private ConsentManagementService consentService;
    private InMemoryPaymentInitiationBindingAdapter bindingAdapter;
    private InMemoryPaymentConsentBindingAuditAdapter auditAdapter;
    private InMemoryPaymentBindingObservabilityAdapter observabilityAdapter;
    private PaymentInitiationConsentBindingService bindingService;
    private Consent authorisedConsent;
    private Consent expiringConsent;

    private double configuredAlertThreshold;
    private int configuredMaxRecentFailures;

    private PaymentInitiationReceipt sinkInitialReceipt;
    private PaymentConsentBindingException sinkReplayException;

    private int totalIoRequests;
    private AtomicInteger ioReadCounter;
    private long ioElapsedMillis;

    @Given("an observable Open Finance payment binding service with alert denial threshold {double} and max recent failures {int}")
    public void givenObservablePaymentBindingService(double alertThreshold, int maxRecentFailures) {
        configuredAlertThreshold = alertThreshold;
        configuredMaxRecentFailures = maxRecentFailures;
        consentRepository = new InMemoryConsentRepository();
        consentService = new ConsentManagementService(consentRepository, 30L);
        bindingAdapter = new InMemoryPaymentInitiationBindingAdapter();
        auditAdapter = new InMemoryPaymentConsentBindingAuditAdapter();
        observabilityAdapter = new InMemoryPaymentBindingObservabilityAdapter();
        bindingService = new PaymentInitiationConsentBindingService(
                consentRepository,
                bindingAdapter,
                auditAdapter,
                observabilityAdapter,
                Clock.systemUTC(),
                true,
                maxRecentFailures,
                alertThreshold,
                4
        );
        authorisedConsent = consentService.authorizeConsent(
                consentService.createConsent("payments", Duration.ofMinutes(30)).consentId());
        expiringConsent = consentService.authorizeConsent(
                consentService.createConsent("payments", Duration.ofMinutes(5)).consentId());
        sinkInitialReceipt = null;
        sinkReplayException = null;
    }

    @When("a payment consent is bound, idempotently replayed with traceparent {string}, and replayed with a new key using a sensitive client header")
    public void whenBoundReplayedAndRejectedWithSensitiveClientHeader(String traceparent) {
        PaymentInitiationReceipt initial = bindingService.initiatePayment(new PaymentInitiationBindingRequest(
                authorisedConsent.consentId(),
                "idem-148-bdd-ok",
                "AE070331234567890123456",
                new BigDecimal("225.00"),
                "AED",
                "tpp-opf-148",
                authorisedConsent.consentId(),
                "ix-148-bdd-1",
                traceparent
        ));
        assertFalse(initial.idempotentReplay());

        PaymentInitiationReceipt replay = bindingService.initiatePayment(new PaymentInitiationBindingRequest(
                authorisedConsent.consentId(),
                "idem-148-bdd-ok",
                "AE070331234567890123456",
                new BigDecimal("225.0"),
                "aed",
                "tpp-opf-148",
                authorisedConsent.consentId(),
                "ix-148-bdd-2",
                traceparent
        ));
        assertTrue(replay.idempotentReplay());
        assertEquals(initial.paymentId(), replay.paymentId());

        try {
            bindingService.initiatePayment(new PaymentInitiationBindingRequest(
                    authorisedConsent.consentId(),
                    "idem-148-bdd-attack",
                    "AE070331234567890123456",
                    new BigDecimal("225.00"),
                    "AED",
                    "Bearer sensitive-payment-client-token",
                    authorisedConsent.consentId(),
                    "ix-148-bdd-3",
                    traceparent
            ));
        } catch (PaymentConsentBindingException ex) {
            assertEquals("CONSENT_ALREADY_CONSUMED", ex.reasonCode());
        }
    }

    @Then("the payment diagnostics snapshot reports status {string} with {long} granted, {long} idempotent replay, {long} denied, {long} replay violation, traceId {string}, and redacted sensitive client values")
    public void thenPaymentDiagnosticsSnapshotReportsHealthyAndRedacted(
            String expectedHealth,
            long expectedGranted,
            long expectedIdempotentReplay,
            long expectedDenied,
            long expectedReplayViolation,
            String expectedTraceId
    ) {
        PaymentBindingObservabilitySnapshot snapshot = bindingService.getObservabilityDiagnostics();
        assertEquals(expectedHealth, snapshot.healthStatus());
        assertTrue(snapshot.auditChainVerified());
        assertEquals(expectedGranted, snapshot.grantedCount());
        assertEquals(expectedIdempotentReplay, snapshot.idempotentReplayCount());
        assertEquals(expectedDenied, snapshot.deniedCount());
        assertEquals(expectedReplayViolation, snapshot.replayViolationCount());
        assertEquals(1, snapshot.recentFailures().size());

        PaymentBindingTelemetryEvent failure = snapshot.recentFailures().get(0);
        assertEquals(expectedTraceId, failure.traceId());
        assertEquals("[REDACTED]", failure.clientId());
        assertFalse(failure.clientId().contains("Bearer"));
        assertEquals(PaymentBindingFailureCategory.REPLAY_VIOLATION, failure.failureCategory());
    }

    @When("a payment consent binding succeeds followed by payload conflict, single-use consent replay, token mismatch, and expired consent denials across {int} requests")
    public void whenClassifiedPaymentDenialsOccur(int totalRequests) {
        assertEquals(5, totalRequests);

        // 1. Granted initial binding
        bindingService.initiatePayment(new PaymentInitiationBindingRequest(
                authorisedConsent.consentId(),
                "idem-148-mix-1",
                "AE070331234567890123456",
                new BigDecimal("150.00"),
                "AED",
                "tpp-opf-148",
                authorisedConsent.consentId(),
                "ix-148-mix-1",
                null
        ));

        // 2. Payload conflict -> IDEMPOTENCY_CONFLICT (409)
        try {
            bindingService.initiatePayment(new PaymentInitiationBindingRequest(
                    authorisedConsent.consentId(),
                    "idem-148-mix-1",
                    "AE070331234567890123456",
                    new BigDecimal("999.00"),
                    "AED",
                    "tpp-opf-148",
                    authorisedConsent.consentId(),
                    "ix-148-mix-2",
                    null
            ));
        } catch (PaymentConsentBindingException ex) {
            assertEquals(PaymentBindingFailureCategory.IDEMPOTENCY_CONFLICT, ex.failureCategory());
            assertTrue(ex.isConflict());
        }

        // 3. Single-use consent replay -> REPLAY_VIOLATION (403)
        try {
            bindingService.initiatePayment(new PaymentInitiationBindingRequest(
                    authorisedConsent.consentId(),
                    "idem-148-mix-2",
                    "AE070331234567890123456",
                    new BigDecimal("150.00"),
                    "AED",
                    "tpp-opf-148",
                    authorisedConsent.consentId(),
                    "ix-148-mix-3",
                    null
            ));
        } catch (PaymentConsentBindingException ex) {
            assertEquals(PaymentBindingFailureCategory.REPLAY_VIOLATION, ex.failureCategory());
        }

        // 4. Token consent mismatch -> AUTH_FAILURE (403)
        try {
            bindingService.initiatePayment(new PaymentInitiationBindingRequest(
                    authorisedConsent.consentId(),
                    "idem-148-mix-3",
                    "AE070331234567890123456",
                    new BigDecimal("150.00"),
                    "AED",
                    "tpp-opf-148",
                    "consent-mismatched",
                    "ix-148-mix-4",
                    null
            ));
        } catch (PaymentConsentBindingException ex) {
            assertEquals(PaymentBindingFailureCategory.AUTH_FAILURE, ex.failureCategory());
        }

        // 5. Expired consent -> CONSENT_STATE_FAILURE (403)
        PaymentInitiationConsentBindingService laterService = new PaymentInitiationConsentBindingService(
                consentRepository,
                bindingAdapter,
                auditAdapter,
                observabilityAdapter,
                Clock.fixed(Instant.now().plus(Duration.ofMinutes(20)), ZoneOffset.UTC),
                true,
                configuredMaxRecentFailures,
                configuredAlertThreshold,
                4
        );
        try {
            laterService.initiatePayment(new PaymentInitiationBindingRequest(
                    expiringConsent.consentId(),
                    "idem-148-mix-4",
                    "AE070331234567890123456",
                    new BigDecimal("75.00"),
                    "AED",
                    "tpp-opf-148",
                    expiringConsent.consentId(),
                    "ix-148-mix-5",
                    null
            ));
        } catch (PaymentConsentBindingException ex) {
            assertEquals(PaymentBindingFailureCategory.CONSENT_STATE_FAILURE, ex.failureCategory());
        }
    }

    @Then("payment diagnostics report status {string} with classified failure categories {string}, {string}, {string}, and {string} and verified SHA-256 audit integrity")
    public void thenPaymentDiagnosticsReportDegradedWithCategories(
            String expectedHealth,
            String cat1,
            String cat2,
            String cat3,
            String cat4
    ) {
        PaymentBindingObservabilitySnapshot snapshot = bindingService.getObservabilityDiagnostics();
        assertEquals(expectedHealth, snapshot.healthStatus());
        assertTrue(snapshot.auditChainVerified());
        assertEquals(5L, snapshot.totalRequests());
        assertEquals(1L, snapshot.grantedCount());
        assertEquals(4L, snapshot.deniedCount());
        assertEquals(1L, snapshot.conflictCount());
        assertEquals(1L, snapshot.replayViolationCount());
        assertTrue(snapshot.denialRate() >= configuredAlertThreshold);
        assertEquals(1L, snapshot.failureCategoryCounts().get(cat1));
        assertEquals(1L, snapshot.failureCategoryCounts().get(cat2));
        assertEquals(1L, snapshot.failureCategoryCounts().get(cat3));
        assertEquals(1L, snapshot.failureCategoryCounts().get(cat4));
    }

    @Given("an observable Open Finance payment binding service whose telemetry sink fails on record")
    public void givenFailingPaymentTelemetrySinkService() {
        consentRepository = new InMemoryConsentRepository();
        consentService = new ConsentManagementService(consentRepository, 30L);
        bindingAdapter = new InMemoryPaymentInitiationBindingAdapter();
        auditAdapter = new InMemoryPaymentConsentBindingAuditAdapter();
        observabilityAdapter = new InMemoryPaymentBindingObservabilityAdapter();
        PaymentBindingObservabilityPort failingPort = new PaymentBindingObservabilityPort() {
            @Override
            public void record(PaymentBindingTelemetryEvent event) {
                throw new IllegalStateException("OTLP telemetry sink unavailable");
            }

            @Override
            public PaymentBindingObservabilitySnapshot snapshot(
                    int maxRecentFailures,
                    boolean auditChainVerified,
                    double alertDenialRateThreshold,
                    int minAlertSamples,
                    long externalSinkFailures,
                    Instant capturedAt
            ) {
                return observabilityAdapter.snapshot(
                        maxRecentFailures, auditChainVerified, alertDenialRateThreshold,
                        minAlertSamples, externalSinkFailures, capturedAt);
            }

            @Override
            public List<PaymentBindingTelemetryEvent> recentFailuresForConsent(String consentId, int maxItems) {
                return observabilityAdapter.recentFailuresForConsent(consentId, maxItems);
            }
        };
        bindingService = new PaymentInitiationConsentBindingService(
                consentRepository,
                bindingAdapter,
                auditAdapter,
                failingPort,
                Clock.systemUTC(),
                true,
                50,
                0.25d,
                4
        );
        authorisedConsent = consentService.authorizeConsent(
                consentService.createConsent("payments", Duration.ofMinutes(30)).consentId());
    }

    @When("a valid payment consent is bound and then replayed with a different idempotency key")
    public void whenValidBoundAndReplayedUnderFailingSink() {
        sinkInitialReceipt = bindingService.initiatePayment(new PaymentInitiationBindingRequest(
                authorisedConsent.consentId(),
                "idem-148-sink-1",
                "AE070331234567890123456",
                new BigDecimal("120.00"),
                "AED",
                "tpp-opf-148-sink",
                authorisedConsent.consentId(),
                "ix-148-sink-1",
                null
        ));
        try {
            bindingService.initiatePayment(new PaymentInitiationBindingRequest(
                    authorisedConsent.consentId(),
                    "idem-148-sink-2",
                    "AE070331234567890123456",
                    new BigDecimal("120.00"),
                    "AED",
                    "tpp-opf-148-sink",
                    authorisedConsent.consentId(),
                    "ix-148-sink-2",
                    null
            ));
        } catch (PaymentConsentBindingException ex) {
            sinkReplayException = ex;
        }
    }

    @Then("the initial payment binds atomically, the replay still fails closed with {string}, and payment diagnostics report status {string} with {long} sink failures")
    public void thenPaymentSinkFailureIsolatedAndObservable(
            String expectedReason,
            String expectedHealth,
            long expectedSinkFailures
    ) {
        assertNotNull(sinkInitialReceipt);
        assertEquals("INITIATED", sinkInitialReceipt.status());
        assertNotNull(sinkReplayException);
        assertEquals(expectedReason, sinkReplayException.reasonCode());

        PaymentBindingObservabilitySnapshot snapshot = bindingService.getObservabilityDiagnostics();
        assertEquals(expectedHealth, snapshot.healthStatus());
        assertEquals(expectedSinkFailures, snapshot.telemetrySinkFailures());
        assertTrue(snapshot.auditChainVerified());
    }

    @When("{int} idempotent payment initiations and {int} single-use replay rejections execute under the bounded repository IO probe")
    public void whenPaymentBurstExecutesUnderIoProbe(int idempotentCount, int deniedCount) {
        totalIoRequests = idempotentCount + deniedCount;
        ioReadCounter = new AtomicInteger();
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
                Clock.systemUTC(),
                true,
                configuredMaxRecentFailures,
                configuredAlertThreshold,
                4
        );

        long startNanos = System.nanoTime();
        for (int i = 0; i < idempotentCount; i++) {
            PaymentInitiationReceipt receipt = bindingService.initiatePayment(new PaymentInitiationBindingRequest(
                    authorisedConsent.consentId(),
                    "idem-148-io-same",
                    "AE070331234567890123456",
                    new BigDecimal("180.00"),
                    "AED",
                    "tpp-opf-148-io",
                    authorisedConsent.consentId(),
                    "ix-148-io-ok-" + i,
                    null
            ));
            assertEquals("INITIATED", receipt.status());
        }
        for (int i = 0; i < deniedCount; i++) {
            try {
                bindingService.initiatePayment(new PaymentInitiationBindingRequest(
                        authorisedConsent.consentId(),
                        "idem-148-io-replay-" + i,
                        "AE070331234567890123456",
                        new BigDecimal("180.00"),
                        "AED",
                        "tpp-opf-148-io",
                        authorisedConsent.consentId(),
                        "ix-148-io-deny-" + i,
                        null
                ));
            } catch (PaymentConsentBindingException ex) {
                assertEquals("CONSENT_ALREADY_CONSUMED", ex.reasonCode());
            }
        }
        ioElapsedMillis = (System.nanoTime() - startNanos) / 1_000_000L;
    }

    @Then("payment recent failure diagnostics remain capped at {int} entries, repository reads stay at most {int} per request with zero filesystem scans, and burst completes within {long} ms")
    public void thenPaymentBoundedRingBufferAndIoBudgetHold(int maxRecentFailures, int maxReadsPerRequest, long maxLatencyMs)
            throws IOException {
        PaymentBindingObservabilitySnapshot snapshot = bindingService.getObservabilityDiagnostics();
        assertEquals(maxRecentFailures, snapshot.recentFailures().size());
        assertEquals(maxRecentFailures, bindingService.getRecentFailures(authorisedConsent.consentId(), maxRecentFailures).size());
        assertTrue(
                ioReadCounter.get() <= totalIoRequests * maxReadsPerRequest,
                "Expected <= " + (totalIoRequests * maxReadsPerRequest) + " reads, got " + ioReadCounter.get()
        );
        assertTrue(
                ioElapsedMillis <= maxLatencyMs,
                "Expected burst <= " + maxLatencyMs + " ms, got " + ioElapsedMillis + " ms"
        );
        for (String rel : List.of(
                "src/main/java/com/xbank/opf/party/application/service/PaymentInitiationConsentBindingService.java",
                "src/main/java/com/xbank/opf/party/infrastructure/adapter/in/web/PaymentInitiationBindingController.java",
                "src/main/java/com/xbank/opf/party/infrastructure/adapter/out/telemetry/InMemoryPaymentBindingObservabilityAdapter.java"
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
