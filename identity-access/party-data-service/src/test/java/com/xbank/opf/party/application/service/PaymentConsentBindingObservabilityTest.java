package com.xbank.opf.party.application.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.xbank.opf.party.application.port.in.BindPaymentInitiationConsentUseCase;
import com.xbank.opf.party.domain.model.Consent;
import com.xbank.opf.party.domain.model.PaymentBindingFailureCategory;
import com.xbank.opf.party.domain.model.PaymentBindingObservabilityDisabledException;
import com.xbank.opf.party.domain.model.PaymentBindingObservabilitySnapshot;
import com.xbank.opf.party.domain.model.PaymentBindingTelemetryEvent;
import com.xbank.opf.party.domain.model.PaymentConsentBindingAuditRecord;
import com.xbank.opf.party.domain.model.PaymentConsentBindingException;
import com.xbank.opf.party.domain.model.PaymentInitiationBindingRequest;
import com.xbank.opf.party.domain.model.PaymentInitiationReceipt;
import com.xbank.opf.party.domain.port.out.ConsentRepositoryPort;
import com.xbank.opf.party.domain.port.out.PaymentBindingObservabilityPort;
import com.xbank.opf.party.domain.port.out.PaymentConsentBindingAuditPort;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryConsentRepository;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryPaymentConsentBindingAuditAdapter;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryPaymentInitiationBindingAdapter;
import com.xbank.opf.party.infrastructure.adapter.out.telemetry.InMemoryPaymentBindingObservabilityAdapter;
import com.xbank.opf.party.infrastructure.config.PartyCapacityConfig;
import com.xbank.opf.party.infrastructure.config.PartyModuleProperties;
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
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.context.properties.bind.validation.BindValidationException;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.validation.autoconfigure.ValidationAutoConfiguration;
import org.springframework.context.annotation.Configuration;

/**
 * Unit, domain, observability resilience, configuration validation, and I/O budget tests for OPF-148.
 */
class PaymentConsentBindingObservabilityTest {

    private static final Instant BASE_TIME = Instant.parse("2027-01-02T14:00:00Z");
    private static final String VALID_TRACEPARENT = "00-7cf92f3577b34da6a3ce929d0e0e4799-00f067aa0ba902c8-01";
    private static final String EXPECTED_TRACE_ID = "7cf92f3577b34da6a3ce929d0e0e4799";

    private InMemoryConsentRepository consentRepository;
    private ConsentManagementService consentService;
    private InMemoryPaymentInitiationBindingAdapter bindingAdapter;
    private InMemoryPaymentConsentBindingAuditAdapter auditAdapter;
    private InMemoryPaymentBindingObservabilityAdapter observabilityAdapter;
    private PaymentInitiationConsentBindingService service;

    @BeforeEach
    void setUp() {
        Clock fixedClock = Clock.fixed(BASE_TIME, ZoneOffset.UTC);
        consentRepository = new InMemoryConsentRepository();
        consentService = new ConsentManagementService(consentRepository, fixedClock, Duration.ofMinutes(30));
        bindingAdapter = new InMemoryPaymentInitiationBindingAdapter();
        auditAdapter = new InMemoryPaymentConsentBindingAuditAdapter();
        observabilityAdapter = new InMemoryPaymentBindingObservabilityAdapter();
        service = new PaymentInitiationConsentBindingService(
                consentRepository,
                bindingAdapter,
                auditAdapter,
                observabilityAdapter,
                fixedClock,
                true,
                10,
                0.50d,
                4
        );
    }

    @Test
    void classifiesAllPaymentBindingReasonCodesAndRedactsSensitiveTelemetryFields() {
        assertEquals(PaymentBindingFailureCategory.NONE, PaymentBindingFailureCategory.classify("PAYMENT_CONSENT_BOUND"));
        assertEquals(PaymentBindingFailureCategory.NONE, PaymentBindingFailureCategory.classify("IDEMPOTENT_REPLAY_RETURNED"));
        assertEquals(200, PaymentBindingFailureCategory.NONE.httpStatus());
        assertFalse(PaymentBindingFailureCategory.NONE.retryable());

        assertEquals(PaymentBindingFailureCategory.AUTH_FAILURE, PaymentBindingFailureCategory.classify("CONSENT_TOKEN_MISMATCH"));
        assertEquals(403, PaymentBindingFailureCategory.AUTH_FAILURE.httpStatus());
        assertFalse(PaymentBindingFailureCategory.AUTH_FAILURE.retryable());

        assertEquals(PaymentBindingFailureCategory.CONSENT_STATE_FAILURE, PaymentBindingFailureCategory.classify("CONSENT_NOT_FOUND"));
        assertEquals(PaymentBindingFailureCategory.CONSENT_STATE_FAILURE, PaymentBindingFailureCategory.classify("CONSENT_EXPIRED"));
        assertEquals(PaymentBindingFailureCategory.CONSENT_STATE_FAILURE, PaymentBindingFailureCategory.classify("CONSENT_REVOKED"));
        assertEquals(PaymentBindingFailureCategory.CONSENT_STATE_FAILURE, PaymentBindingFailureCategory.classify("CONSENT_NOT_AUTHORISED"));

        assertEquals(PaymentBindingFailureCategory.SCOPE_VIOLATION, PaymentBindingFailureCategory.classify("CONSENT_SCOPE_INSUFFICIENT"));
        assertEquals(PaymentBindingFailureCategory.REPLAY_VIOLATION, PaymentBindingFailureCategory.classify("CONSENT_ALREADY_CONSUMED"));
        assertEquals(403, PaymentBindingFailureCategory.REPLAY_VIOLATION.httpStatus());
        assertFalse(PaymentBindingFailureCategory.REPLAY_VIOLATION.retryable());

        assertEquals(PaymentBindingFailureCategory.IDEMPOTENCY_CONFLICT, PaymentBindingFailureCategory.classify("IDEMPOTENCY_PAYLOAD_CONFLICT"));
        assertEquals(409, PaymentBindingFailureCategory.IDEMPOTENCY_CONFLICT.httpStatus());
        assertFalse(PaymentBindingFailureCategory.IDEMPOTENCY_CONFLICT.retryable());

        assertEquals(PaymentBindingFailureCategory.VALIDATION_FAILURE, PaymentBindingFailureCategory.classify("IDEMPOTENCY_KEY_REQUIRED"));
        assertEquals(PaymentBindingFailureCategory.VALIDATION_FAILURE, PaymentBindingFailureCategory.classify("INVALID_PAYMENT_REQUEST"));
        assertEquals(PaymentBindingFailureCategory.VALIDATION_FAILURE, PaymentBindingFailureCategory.classify("INVALID_DIAGNOSTIC_LIMIT"));
        assertEquals(PaymentBindingFailureCategory.VALIDATION_FAILURE, PaymentBindingFailureCategory.classify(null));
        assertEquals(PaymentBindingFailureCategory.VALIDATION_FAILURE, PaymentBindingFailureCategory.classify("   "));

        assertEquals(PaymentBindingFailureCategory.SYSTEM_FAILURE, PaymentBindingFailureCategory.classify("PAYMENT_OBSERVABILITY_DISABLED"));
        assertEquals(PaymentBindingFailureCategory.SYSTEM_FAILURE, PaymentBindingFailureCategory.classify("UNKNOWN_REASON"));
        assertEquals(503, PaymentBindingFailureCategory.SYSTEM_FAILURE.httpStatus());
        assertTrue(PaymentBindingFailureCategory.SYSTEM_FAILURE.retryable());

        // W3C traceparent validation & normalization
        assertTrue(PaymentBindingTelemetryEvent.isValidTraceparent(VALID_TRACEPARENT));
        assertFalse(PaymentBindingTelemetryEvent.isValidTraceparent(null));
        assertFalse(PaymentBindingTelemetryEvent.isValidTraceparent("malformed"));
        assertFalse(PaymentBindingTelemetryEvent.isValidTraceparent("00-00000000000000000000000000000000-00f067aa0ba902c8-01"));
        assertFalse(PaymentBindingTelemetryEvent.isValidTraceparent("00-7cf92f3577b34da6a3ce929d0e0e4799-0000000000000000-01"));
        assertEquals(VALID_TRACEPARENT, PaymentBindingTelemetryEvent.normalizeOrGenerateTraceparent(VALID_TRACEPARENT));
        String generated = PaymentBindingTelemetryEvent.normalizeOrGenerateTraceparent("Bearer forged");
        assertTrue(PaymentBindingTelemetryEvent.isValidTraceparent(generated));
        assertNotEquals("Bearer forged", generated);
        assertEquals(EXPECTED_TRACE_ID, PaymentBindingTelemetryEvent.extractTraceId(VALID_TRACEPARENT));
        assertEquals("", PaymentBindingTelemetryEvent.extractTraceId("malformed"));

        // PII / credential redaction
        assertNull(PaymentBindingTelemetryEvent.redactSensitive(null));
        assertEquals("[REDACTED]", PaymentBindingTelemetryEvent.redactSensitive("Bearer eyJabc"));
        assertEquals("[REDACTED]", PaymentBindingTelemetryEvent.redactSensitive("eyJhbGciOiJSUzI1NiJ9.payload.sig"));
        assertEquals("[REDACTED]", PaymentBindingTelemetryEvent.redactSensitive("DPoP proof-val"));
        assertEquals("[REDACTED]", PaymentBindingTelemetryEvent.redactSensitive("key-with-token=abc"));
        assertEquals("[REDACTED]", PaymentBindingTelemetryEvent.redactSensitive("key-with-secret=abc"));
        assertEquals("[REDACTED]", PaymentBindingTelemetryEvent.redactSensitive("key-with-password=abc"));
        assertEquals("[REDACTED]", PaymentBindingTelemetryEvent.redactSensitive("x".repeat(130)));
        assertEquals("tpp-pisp-safe", PaymentBindingTelemetryEvent.redactSensitive(" tpp-pisp-safe "));

        // Backward-compatible exception constructor & traceparent/category enrichment
        PaymentConsentBindingException legacyEx = new PaymentConsentBindingException(
                "CONSENT_ALREADY_CONSUMED", "Already consumed", "aud-leg", "hash-leg", false);
        assertEquals("", legacyEx.traceparent());
        assertEquals("", legacyEx.traceId());
        assertEquals(PaymentBindingFailureCategory.REPLAY_VIOLATION, legacyEx.failureCategory());
        assertFalse(legacyEx.retryable());

        PaymentConsentBindingException enrichedEx = new PaymentConsentBindingException(
                "IDEMPOTENCY_PAYLOAD_CONFLICT", "Mutated payload", "aud-enr", "hash-enr", true, VALID_TRACEPARENT);
        assertEquals(VALID_TRACEPARENT, enrichedEx.traceparent());
        assertEquals(EXPECTED_TRACE_ID, enrichedEx.traceId());
        assertEquals(PaymentBindingFailureCategory.IDEMPOTENCY_CONFLICT, enrichedEx.failureCategory());
        assertTrue(enrichedEx.isConflict());

        // Defensive snapshot/adapter guards
        PaymentBindingObservabilitySnapshot emptyCollections = new PaymentBindingObservabilitySnapshot(
                PaymentBindingObservabilitySnapshot.HEALTH_HEALTHY, true, 0L, 0L, 0L, 0L, 0L, 0L,
                0.0d, 0L, 0L, 0L, null, null, null, BASE_TIME);
        assertTrue(emptyCollections.reasonCodeCounts().isEmpty());
        assertTrue(emptyCollections.failureCategoryCounts().isEmpty());
        assertTrue(emptyCollections.recentFailures().isEmpty());

        assertThrows(IllegalArgumentException.class, () -> new InMemoryPaymentBindingObservabilityAdapter(0));
        assertThrows(IllegalArgumentException.class, () -> new InMemoryPaymentBindingObservabilityAdapter(501));

        // Negative latency fails closed
        assertThrows(IllegalArgumentException.class, () -> new PaymentBindingTelemetryEvent(
                "evt-1", "INITIATE_PAYMENT", "c-1", "pay-1", "idem-1", "tpp-1", "ix-1", VALID_TRACEPARENT, "",
                PaymentConsentBindingAuditRecord.Outcome.GRANTED, "PAYMENT_CONSENT_BOUND",
                PaymentBindingFailureCategory.NONE, false, 201, -1L, "aud-1", "hash-1", BASE_TIME
        ));
    }

    @Test
    void recordsClassifiedMetricsLatencyP95AndCriticalHealthOnAuditChainTampering() {
        Consent consent = consentService.authorizeConsent(
                consentService.createConsent("payments", Duration.ofHours(1)).consentId());

        // 1. Initial binding (201) + idempotent retry with different traceparent (200; fingerprint unchanged!)
        PaymentInitiationReceipt initial = service.initiatePayment(new PaymentInitiationBindingRequest(
                consent.consentId(), "idem-obs-1", "AE070331234567890123456",
                new BigDecimal("400.00"), "AED", "tpp-pisp-148", consent.consentId(), "ix-obs-1", VALID_TRACEPARENT));
        PaymentInitiationReceipt replay = service.initiatePayment(new PaymentInitiationBindingRequest(
                consent.consentId(), "idem-obs-1", "AE070331234567890123456",
                new BigDecimal("400.0"), "aed", "tpp-pisp-148", consent.consentId(), "ix-obs-2",
                "00-8cf92f3577b34da6a3ce929d0e0e4711-00f067aa0ba902c9-01"));
        assertEquals(initial.paymentId(), replay.paymentId());
        assertTrue(replay.idempotentReplay());

        // 2. Payload conflict (409) + single-use consent replay (403) + token mismatch (403)
        PaymentConsentBindingException conflict = assertThrows(PaymentConsentBindingException.class, () ->
                service.initiatePayment(new PaymentInitiationBindingRequest(
                        consent.consentId(), "idem-obs-1", "AE070331234567890123456",
                        new BigDecimal("999.00"), "AED", "tpp-pisp-148", consent.consentId(), "ix-obs-3", VALID_TRACEPARENT)));
        assertEquals(PaymentBindingFailureCategory.IDEMPOTENCY_CONFLICT, conflict.failureCategory());
        assertEquals(EXPECTED_TRACE_ID, conflict.traceId());

        PaymentConsentBindingException replayAttack = assertThrows(PaymentConsentBindingException.class, () ->
                service.initiatePayment(new PaymentInitiationBindingRequest(
                        consent.consentId(), "idem-obs-2", "AE070331234567890123456",
                        new BigDecimal("400.00"), "AED", "tpp-pisp-148", consent.consentId(), "ix-obs-4", VALID_TRACEPARENT)));
        assertEquals(PaymentBindingFailureCategory.REPLAY_VIOLATION, replayAttack.failureCategory());
        assertEquals(EXPECTED_TRACE_ID, replayAttack.traceId());

        // 3. Another authorized consent succeeds so denialRate stays < 0.50 (2/5 = 0.40) -> HEALTHY
        Consent secondConsent = consentService.authorizeConsent(
                consentService.createConsent("payments", Duration.ofHours(1)).consentId());
        service.initiatePayment(new PaymentInitiationBindingRequest(
                secondConsent.consentId(), "idem-obs-second", "AE070331234567890123456",
                new BigDecimal("120.00"), "AED", "tpp-pisp-148", secondConsent.consentId(), "ix-obs-5", VALID_TRACEPARENT));

        PaymentBindingObservabilitySnapshot snapshot = service.getObservabilityDiagnostics();
        assertEquals(PaymentBindingObservabilitySnapshot.HEALTH_HEALTHY, snapshot.healthStatus());
        assertTrue(snapshot.auditChainVerified());
        assertEquals(5L, snapshot.totalRequests());
        assertEquals(2L, snapshot.grantedCount());
        assertEquals(1L, snapshot.idempotentReplayCount());
        assertEquals(2L, snapshot.deniedCount());
        assertEquals(1L, snapshot.conflictCount());
        assertEquals(1L, snapshot.replayViolationCount());
        assertTrue(snapshot.maxLatencyMicros() >= snapshot.p95LatencyMicros());
        assertEquals(2L, snapshot.reasonCodeCounts().get("PAYMENT_CONSENT_BOUND"));
        assertEquals(1L, snapshot.reasonCodeCounts().get("IDEMPOTENT_REPLAY_RETURNED"));
        assertEquals(1L, snapshot.reasonCodeCounts().get("IDEMPOTENCY_PAYLOAD_CONFLICT"));
        assertEquals(1L, snapshot.reasonCodeCounts().get("CONSENT_ALREADY_CONSUMED"));
        assertEquals(2, snapshot.recentFailures().size());

        List<PaymentBindingTelemetryEvent> consentFailures = service.getRecentFailures(consent.consentId(), 1);
        assertEquals(1, consentFailures.size());
        assertEquals("CONSENT_ALREADY_CONSUMED", consentFailures.get(0).reasonCode());

        // Tampered audit chain forces CRITICAL health immediately
        PaymentConsentBindingAuditPort tamperedAuditPort = new PaymentConsentBindingAuditPort() {
            @Override
            public PaymentConsentBindingAuditRecord append(
                    String auditId, String consentId, String paymentId, String idempotencyKey,
                    String clientId, String interactionId, PaymentConsentBindingAuditRecord.Outcome outcome,
                    String fromState, String toState, String reasonCode, String payloadFingerprint, Instant recordedAt
            ) {
                return auditAdapter.append(auditId, consentId, paymentId, idempotencyKey, clientId, interactionId,
                        outcome, fromState, toState, reasonCode, payloadFingerprint, recordedAt);
            }

            @Override
            public PaymentConsentBindingAuditRecord record(PaymentConsentBindingAuditRecord entry) {
                return auditAdapter.record(entry);
            }

            @Override
            public List<PaymentConsentBindingAuditRecord> findByConsentId(String consentId) {
                return auditAdapter.findByConsentId(consentId);
            }

            @Override
            public List<PaymentConsentBindingAuditRecord> findByIdempotencyKey(String idempotencyKey) {
                return auditAdapter.findByIdempotencyKey(idempotencyKey);
            }

            @Override
            public List<PaymentConsentBindingAuditRecord> findAll() {
                return auditAdapter.findAll();
            }

            @Override
            public boolean verifyChainIntegrity() {
                return false;
            }
        };
        PaymentInitiationConsentBindingService tamperedService = new PaymentInitiationConsentBindingService(
                consentRepository,
                bindingAdapter,
                tamperedAuditPort,
                observabilityAdapter,
                Clock.fixed(BASE_TIME, ZoneOffset.UTC),
                true,
                10,
                0.50d,
                4
        );
        PaymentBindingObservabilitySnapshot criticalSnapshot = tamperedService.getObservabilityDiagnostics();
        assertEquals(PaymentBindingObservabilitySnapshot.HEALTH_CRITICAL, criticalSnapshot.healthStatus());
        assertFalse(criticalSnapshot.auditChainVerified());
    }

    @Test
    void enforcesKillSwitchBoundsNoopPortAndSinkFailureIsolation() {
        Consent consent = consentService.authorizeConsent(
                consentService.createConsent("payments", Duration.ofHours(1)).consentId());

        // Kill switch disabled fails closed on diagnostics queries while keeping payment binding working
        PaymentInitiationConsentBindingService disabledService = new PaymentInitiationConsentBindingService(
                consentRepository,
                bindingAdapter,
                auditAdapter,
                observabilityAdapter,
                Clock.fixed(BASE_TIME, ZoneOffset.UTC),
                false,
                10,
                0.25d,
                4
        );
        PaymentInitiationReceipt receipt = disabledService.initiatePayment(new PaymentInitiationBindingRequest(
                consent.consentId(), "idem-ks-1", "AE070331234567890123456",
                new BigDecimal("100.00"), "AED", "tpp-ks-148", consent.consentId(), "ix-ks-1", VALID_TRACEPARENT));
        assertEquals("INITIATED", receipt.status());
        PaymentBindingObservabilityDisabledException disabledEx = assertThrows(
                PaymentBindingObservabilityDisabledException.class,
                disabledService::getObservabilityDiagnostics
        );
        assertEquals("PAYMENT_OBSERVABILITY_DISABLED", disabledEx.reasonCode());
        assertThrows(PaymentBindingObservabilityDisabledException.class,
                () -> disabledService.getRecentFailures(consent.consentId(), 5));

        // Out-of-bounds maxItems and blank consentId fail closed
        assertThrows(IllegalArgumentException.class, () -> service.getRecentFailures(consent.consentId(), 0));
        assertThrows(IllegalArgumentException.class, () -> service.getRecentFailures(consent.consentId(), 11));
        assertThrows(IllegalArgumentException.class, () -> service.getRecentFailures(" ", 5));

        // Invalid constructor bounds fail fast
        assertThrows(IllegalArgumentException.class, () -> new PaymentInitiationConsentBindingService(
                consentRepository, bindingAdapter, auditAdapter, observabilityAdapter,
                Clock.fixed(BASE_TIME, ZoneOffset.UTC), true, 0, 0.25d, 4));
        assertThrows(IllegalArgumentException.class, () -> new PaymentInitiationConsentBindingService(
                consentRepository, bindingAdapter, auditAdapter, observabilityAdapter,
                Clock.fixed(BASE_TIME, ZoneOffset.UTC), true, 501, 0.25d, 4));
        assertThrows(IllegalArgumentException.class, () -> new PaymentInitiationConsentBindingService(
                consentRepository, bindingAdapter, auditAdapter, observabilityAdapter,
                Clock.fixed(BASE_TIME, ZoneOffset.UTC), true, 10, 1.5d, 4));
        assertThrows(IllegalArgumentException.class, () -> new PaymentInitiationConsentBindingService(
                consentRepository, bindingAdapter, auditAdapter, observabilityAdapter,
                Clock.fixed(BASE_TIME, ZoneOffset.UTC), true, 10, -0.1d, 4));
        assertThrows(IllegalArgumentException.class, () -> new PaymentInitiationConsentBindingService(
                consentRepository, bindingAdapter, auditAdapter, observabilityAdapter,
                Clock.fixed(BASE_TIME, ZoneOffset.UTC), true, 10, Double.NaN, 4));
        assertThrows(IllegalArgumentException.class, () -> new PaymentInitiationConsentBindingService(
                consentRepository, bindingAdapter, auditAdapter, observabilityAdapter,
                Clock.fixed(BASE_TIME, ZoneOffset.UTC), true, 10, 0.25d, 0));

        // No-op port behaves deterministically for legacy 4-arg callers
        PaymentBindingObservabilityPort noop = PaymentBindingObservabilityPort.noop();
        PaymentInitiationConsentBindingService legacyService = new PaymentInitiationConsentBindingService(
                consentRepository, bindingAdapter, auditAdapter, Clock.fixed(BASE_TIME, ZoneOffset.UTC));
        PaymentBindingObservabilitySnapshot noopSnap = legacyService.getObservabilityDiagnostics();
        assertEquals(PaymentBindingObservabilitySnapshot.HEALTH_HEALTHY, noopSnap.healthStatus());
        assertEquals(0L, noopSnap.totalRequests());
        assertTrue(noop.recentFailuresForConsent(consent.consentId(), 5).isEmpty());

        // 5-arg constructor defaults cleanly
        Consent consent5Arg = consentService.authorizeConsent(
                consentService.createConsent("payments", Duration.ofHours(1)).consentId());
        PaymentInitiationConsentBindingService fiveArg = new PaymentInitiationConsentBindingService(
                consentRepository, new InMemoryPaymentInitiationBindingAdapter(),
                new InMemoryPaymentConsentBindingAuditAdapter(),
                new InMemoryPaymentBindingObservabilityAdapter(),
                Clock.fixed(BASE_TIME, ZoneOffset.UTC));
        fiveArg.initiatePayment(new PaymentInitiationBindingRequest(
                consent5Arg.consentId(), "idem-5arg", "AE070331234567890123456",
                new BigDecimal("50.00"), "AED", "tpp-5arg", consent5Arg.consentId(), "ix-5arg"));
        assertEquals(1L, fiveArg.getObservabilityDiagnostics().grantedCount());
    }

    @Test
    void enforcesBoundedLatencyWindowRingBufferIoBudgetAndConfigValidation() throws IOException {
        Consent consent = consentService.authorizeConsent(
                consentService.createConsent("payments", Duration.ofHours(1)).consentId());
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
        InMemoryPaymentBindingObservabilityAdapter boundedObs = new InMemoryPaymentBindingObservabilityAdapter(10);
        PaymentInitiationConsentBindingService boundedService = new PaymentInitiationConsentBindingService(
                countingRepo,
                new InMemoryPaymentInitiationBindingAdapter(),
                new InMemoryPaymentConsentBindingAuditAdapter(),
                boundedObs,
                Clock.fixed(BASE_TIME, ZoneOffset.UTC),
                true,
                10,
                0.90d,
                4
        );

        long startNanos = System.nanoTime();
        for (int i = 0; i < 64; i++) {
            boundedService.initiatePayment(new PaymentInitiationBindingRequest(
                    consent.consentId(), "idem-io-same", "AE070331234567890123456",
                    new BigDecimal("210.00"), "AED", "tpp-io-148", consent.consentId(), "ix-io-ok-" + i, VALID_TRACEPARENT));
        }
        for (int i = 0; i < 20; i++) {
            final String replayKey = "idem-io-replay-" + i;
            assertThrows(PaymentConsentBindingException.class, () ->
                    boundedService.initiatePayment(new PaymentInitiationBindingRequest(
                            consent.consentId(), replayKey, "AE070331234567890123456",
                            new BigDecimal("210.00"), "AED", "tpp-io-148", consent.consentId(), "ix-io-deny", VALID_TRACEPARENT)));
        }
        long elapsedMs = (System.nanoTime() - startNanos) / 1_000_000L;
        assertEquals(84, repoReads.get());
        assertTrue(elapsedMs <= 500L, "Burst exceeded 500 ms budget: " + elapsedMs + " ms");
        assertEquals(10, boundedService.getObservabilityDiagnostics().recentFailures().size());

        // Push > 1050 deterministic telemetry events into a fresh adapter to verify circular latency buffer wrap
        InMemoryPaymentBindingObservabilityAdapter wrapObs = new InMemoryPaymentBindingObservabilityAdapter(10);
        for (int i = 0; i < 1050; i++) {
            wrapObs.record(new PaymentBindingTelemetryEvent(
                    "evt-wrap-" + i, "INITIATE_PAYMENT", consent.consentId(), "pay-" + i, "idem-" + i,
                    "tpp-wrap", "ix-wrap", VALID_TRACEPARENT, "",
                    PaymentConsentBindingAuditRecord.Outcome.GRANTED, "PAYMENT_CONSENT_BOUND",
                    PaymentBindingFailureCategory.NONE, false, 201, i + 1L, "aud-" + i, "hash-" + i, BASE_TIME
            ));
        }
        PaymentBindingObservabilitySnapshot wrapped = wrapObs.snapshot(10, true, 0.90d, 4, 0L, BASE_TIME);
        assertTrue(wrapped.p95LatencyMicros() >= 995L);
        assertEquals(1050L, wrapped.maxLatencyMicros());

        // Static check: zero filesystem scans in request paths
        for (String rel : List.of(
                "src/main/java/com/xbank/opf/party/application/service/PaymentInitiationConsentBindingService.java",
                "src/main/java/com/xbank/opf/party/infrastructure/adapter/in/web/PaymentInitiationBindingController.java",
                "src/main/java/com/xbank/opf/party/infrastructure/adapter/out/telemetry/InMemoryPaymentBindingObservabilityAdapter.java"
        )) {
            String src = Files.readString(Path.of(rel), StandardCharsets.UTF_8);
            assertFalse(src.contains("Files.walk"));
            assertFalse(src.contains("Files.list"));
            assertFalse(src.contains("java.io.File"));
        }

        // Twelve-Factor config validation for opf.payment-binding-observability.*
        new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(ValidationAutoConfiguration.class))
                .withUserConfiguration(PropsConfig.class)
                .withPropertyValues(
                        "opf.payment-binding-observability.max-recent-failures=0",
                        "opf.payment-binding-observability.alert-denial-rate-threshold=1.5"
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
                        "opf.payment-binding-observability.enabled=true",
                        "opf.payment-binding-observability.max-recent-failures=25",
                        "opf.payment-binding-observability.alert-denial-rate-threshold=0.30",
                        "opf.payment-binding-observability.min-alert-samples=5"
                )
                .run(ctx -> {
                    assertNull(ctx.getStartupFailure());
                    PartyModuleProperties props = ctx.getBean(PartyModuleProperties.class);
                    assertTrue(props.getPaymentBindingObservability().isEnabled());
                    assertEquals(25, props.getPaymentBindingObservability().getMaxRecentFailures());
                    assertEquals(0.30d, props.getPaymentBindingObservability().getAlertDenialRateThreshold());
                    assertEquals(5, props.getPaymentBindingObservability().getMinAlertSamples());

                    PartyCapacityConfig capacityConfig = new PartyCapacityConfig();
                    BindPaymentInitiationConsentUseCase wired = capacityConfig.bindPaymentInitiationConsentUseCase(
                            consentRepository,
                            new InMemoryPaymentInitiationBindingAdapter(),
                            auditAdapter,
                            new InMemoryPaymentBindingObservabilityAdapter(),
                            props
                    );
                    assertEquals(PaymentBindingObservabilitySnapshot.HEALTH_HEALTHY,
                            wired.getObservabilityDiagnostics().healthStatus());
                });
    }

    @Configuration
    @EnableConfigurationProperties(PartyModuleProperties.class)
    static class PropsConfig {
    }
}
