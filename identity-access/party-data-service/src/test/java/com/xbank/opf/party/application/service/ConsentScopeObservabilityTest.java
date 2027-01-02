package com.xbank.opf.party.application.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.xbank.opf.party.application.port.in.EnforceConsentScopeUseCase;
import com.xbank.opf.party.domain.model.AispAccountNotFoundException;
import com.xbank.opf.party.domain.model.Consent;
import com.xbank.opf.party.domain.model.ConsentEnforcementFailureCategory;
import com.xbank.opf.party.domain.model.ConsentObservabilityDisabledException;
import com.xbank.opf.party.domain.model.ConsentObservabilitySnapshot;
import com.xbank.opf.party.domain.model.ConsentScopeAuditEntry;
import com.xbank.opf.party.domain.model.ConsentScopeConcurrencyConflictException;
import com.xbank.opf.party.domain.model.ConsentScopeEnforcementDecision;
import com.xbank.opf.party.domain.model.ConsentScopeEnforcementException;
import com.xbank.opf.party.domain.model.ConsentScopeTelemetryEvent;
import com.xbank.opf.party.domain.model.ConsentTokenContext;
import com.xbank.opf.party.domain.port.out.ConsentRepositoryPort;
import com.xbank.opf.party.domain.port.out.ConsentScopeAuditPort;
import com.xbank.opf.party.domain.port.out.ConsentScopeObservabilityPort;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryAispDataAdapter;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryConsentRepository;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryConsentScopeAuditAdapter;
import com.xbank.opf.party.infrastructure.adapter.out.telemetry.InMemoryConsentScopeObservabilityAdapter;
import com.xbank.opf.party.infrastructure.config.PartyCapacityConfig;
import com.xbank.opf.party.infrastructure.config.PartyModuleProperties;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.Set;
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
 * Unit, domain, observability resilience, configuration validation, and I/O budget tests for OPF-147.
 */
class ConsentScopeObservabilityTest {

    private static final Instant BASE_TIME = Instant.parse("2027-01-02T12:00:00Z");
    private static final String VALID_TRACEPARENT = "00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01";

    private InMemoryConsentRepository consentRepository;
    private ConsentManagementService consentService;
    private InMemoryConsentScopeAuditAdapter auditAdapter;
    private InMemoryConsentScopeObservabilityAdapter observabilityAdapter;
    private ConsentScopeEnforcementService service;

    @BeforeEach
    void setUp() {
        Clock fixedClock = Clock.fixed(BASE_TIME, ZoneOffset.UTC);
        consentRepository = new InMemoryConsentRepository();
        consentService = new ConsentManagementService(consentRepository, fixedClock, Duration.ofMinutes(30));
        auditAdapter = new InMemoryConsentScopeAuditAdapter();
        observabilityAdapter = new InMemoryConsentScopeObservabilityAdapter();
        service = new ConsentScopeEnforcementService(
                consentRepository,
                new InMemoryAispDataAdapter(),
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
    void classifiesAllFailureReasonCodesAndRedactsSensitiveTelemetryFields() {
        assertEquals(ConsentEnforcementFailureCategory.NONE, ConsentEnforcementFailureCategory.classify("CONSENT_SCOPE_GRANTED"));
        assertEquals(ConsentEnforcementFailureCategory.NONE, ConsentEnforcementFailureCategory.classify("CONSENT_REVOKED_ATOMIC"));
        assertEquals(200, ConsentEnforcementFailureCategory.NONE.httpStatus());
        assertFalse(ConsentEnforcementFailureCategory.NONE.retryable());

        assertEquals(ConsentEnforcementFailureCategory.AUTH_FAILURE, ConsentEnforcementFailureCategory.classify("TOKEN_UNAUTHENTICATED"));
        assertEquals(ConsentEnforcementFailureCategory.AUTH_FAILURE, ConsentEnforcementFailureCategory.classify("TOKEN_NOT_CLIENT_BOUND"));
        assertEquals(ConsentEnforcementFailureCategory.AUTH_FAILURE, ConsentEnforcementFailureCategory.classify("TOKEN_EXPIRED"));
        assertEquals(ConsentEnforcementFailureCategory.AUTH_FAILURE, ConsentEnforcementFailureCategory.classify("TOKEN_CONSENT_MISMATCH"));
        assertEquals(403, ConsentEnforcementFailureCategory.AUTH_FAILURE.httpStatus());
        assertFalse(ConsentEnforcementFailureCategory.AUTH_FAILURE.retryable());

        assertEquals(ConsentEnforcementFailureCategory.CONSENT_STATE_FAILURE, ConsentEnforcementFailureCategory.classify("CONSENT_NOT_FOUND"));
        assertEquals(ConsentEnforcementFailureCategory.CONSENT_STATE_FAILURE, ConsentEnforcementFailureCategory.classify("CONSENT_EXPIRED"));
        assertEquals(ConsentEnforcementFailureCategory.CONSENT_STATE_FAILURE, ConsentEnforcementFailureCategory.classify("CONSENT_REVOKED"));
        assertEquals(ConsentEnforcementFailureCategory.CONSENT_STATE_FAILURE, ConsentEnforcementFailureCategory.classify("CONSENT_NOT_AUTHORISED"));

        assertEquals(ConsentEnforcementFailureCategory.SCOPE_VIOLATION, ConsentEnforcementFailureCategory.classify("CONSENT_SCOPE_INSUFFICIENT"));
        assertEquals(ConsentEnforcementFailureCategory.SCOPE_VIOLATION, ConsentEnforcementFailureCategory.classify("TOKEN_SCOPE_INSUFFICIENT"));

        assertEquals(ConsentEnforcementFailureCategory.CONCURRENCY_CONFLICT, ConsentEnforcementFailureCategory.classify("CONSENT_VERSION_CONFLICT"));
        assertEquals(ConsentEnforcementFailureCategory.CONCURRENCY_CONFLICT, ConsentEnforcementFailureCategory.classify("CONSENT_CONCURRENCY_CONFLICT"));
        assertEquals(409, ConsentEnforcementFailureCategory.CONCURRENCY_CONFLICT.httpStatus());
        assertTrue(ConsentEnforcementFailureCategory.CONCURRENCY_CONFLICT.retryable());

        assertEquals(ConsentEnforcementFailureCategory.VALIDATION_FAILURE, ConsentEnforcementFailureCategory.classify("INVALID_SCOPE_REQUEST"));
        assertEquals(ConsentEnforcementFailureCategory.VALIDATION_FAILURE, ConsentEnforcementFailureCategory.classify("INVALID_VERSION_HEADER"));
        assertEquals(ConsentEnforcementFailureCategory.VALIDATION_FAILURE, ConsentEnforcementFailureCategory.classify("INVALID_DIAGNOSTIC_LIMIT"));
        assertEquals(ConsentEnforcementFailureCategory.VALIDATION_FAILURE, ConsentEnforcementFailureCategory.classify(null));
        assertEquals(ConsentEnforcementFailureCategory.VALIDATION_FAILURE, ConsentEnforcementFailureCategory.classify("   "));

        assertEquals(ConsentEnforcementFailureCategory.RESOURCE_NOT_FOUND, ConsentEnforcementFailureCategory.classify("ACCOUNT_NOT_FOUND"));
        assertEquals(404, ConsentEnforcementFailureCategory.RESOURCE_NOT_FOUND.httpStatus());

        assertEquals(ConsentEnforcementFailureCategory.SYSTEM_FAILURE, ConsentEnforcementFailureCategory.classify("CONSENT_OBSERVABILITY_DISABLED"));
        assertEquals(ConsentEnforcementFailureCategory.SYSTEM_FAILURE, ConsentEnforcementFailureCategory.classify("UNKNOWN_REASON"));
        assertEquals(503, ConsentEnforcementFailureCategory.SYSTEM_FAILURE.httpStatus());
        assertTrue(ConsentEnforcementFailureCategory.SYSTEM_FAILURE.retryable());

        // W3C traceparent validation & normalization
        assertTrue(ConsentScopeTelemetryEvent.isValidTraceparent(VALID_TRACEPARENT));
        assertFalse(ConsentScopeTelemetryEvent.isValidTraceparent(null));
        assertFalse(ConsentScopeTelemetryEvent.isValidTraceparent("invalid"));
        assertFalse(ConsentScopeTelemetryEvent.isValidTraceparent("00-00000000000000000000000000000000-00f067aa0ba902b7-01"));
        assertFalse(ConsentScopeTelemetryEvent.isValidTraceparent("00-4bf92f3577b34da6a3ce929d0e0e4736-0000000000000000-01"));
        assertEquals(VALID_TRACEPARENT, ConsentScopeTelemetryEvent.normalizeOrGenerateTraceparent(VALID_TRACEPARENT));
        String generated = ConsentScopeTelemetryEvent.normalizeOrGenerateTraceparent("Bearer bad-header");
        assertTrue(ConsentScopeTelemetryEvent.isValidTraceparent(generated));
        assertNotEquals("Bearer bad-header", generated);
        assertEquals("4bf92f3577b34da6a3ce929d0e0e4736", ConsentScopeTelemetryEvent.extractTraceId(VALID_TRACEPARENT));
        assertEquals("", ConsentScopeTelemetryEvent.extractTraceId("malformed"));

        // PII / credential redaction
        assertNull(ConsentScopeTelemetryEvent.redactSensitive(null));
        assertEquals("[REDACTED]", ConsentScopeTelemetryEvent.redactSensitive("Bearer eyJabc"));
        assertEquals("[REDACTED]", ConsentScopeTelemetryEvent.redactSensitive("eyJhbGciOiJSUzI1NiJ9.payload.sig"));
        assertEquals("[REDACTED]", ConsentScopeTelemetryEvent.redactSensitive("DPoP proof-val"));
        assertEquals("[REDACTED]", ConsentScopeTelemetryEvent.redactSensitive("client-with-token=abc"));
        assertEquals("[REDACTED]", ConsentScopeTelemetryEvent.redactSensitive("client-with-secret=abc"));
        assertEquals("[REDACTED]", ConsentScopeTelemetryEvent.redactSensitive("x".repeat(130)));
        assertEquals("tpp-safe-01", ConsentScopeTelemetryEvent.redactSensitive(" tpp-safe-01 "));

        // Backward-compatible exception constructors and defensive snapshot/adapter guards
        ConsentScopeEnforcementException legacyEx = new ConsentScopeEnforcementException(
                "CONSENT_EXPIRED", "Expired", "aud-leg", "hash-leg");
        assertEquals("", legacyEx.traceparent());
        assertEquals("", legacyEx.traceId());
        assertEquals(ConsentEnforcementFailureCategory.CONSENT_STATE_FAILURE, legacyEx.failureCategory());

        ConsentScopeConcurrencyConflictException legacyConflict = new ConsentScopeConcurrencyConflictException(
                "CONSENT_VERSION_CONFLICT", "Stale", "aud-c", "hash-c", 1L, 2L);
        assertEquals(1L, legacyConflict.expectedVersion());
        assertEquals(2L, legacyConflict.actualVersion());
        assertEquals("", legacyConflict.traceparent());
        assertTrue(legacyConflict.retryable());

        ConsentObservabilitySnapshot emptyCollections = new ConsentObservabilitySnapshot(
                ConsentObservabilitySnapshot.HEALTH_HEALTHY, true, 0L, 0L, 0L, 0L, 0L,
                0.0d, 0L, 0L, 0L, null, null, null, BASE_TIME);
        assertTrue(emptyCollections.reasonCodeCounts().isEmpty());
        assertTrue(emptyCollections.failureCategoryCounts().isEmpty());
        assertTrue(emptyCollections.recentFailures().isEmpty());

        assertThrows(IllegalArgumentException.class, () -> new InMemoryConsentScopeObservabilityAdapter(0));
        assertThrows(IllegalArgumentException.class, () -> new InMemoryConsentScopeObservabilityAdapter(501));

        // Negative latency fails closed
        assertThrows(IllegalArgumentException.class, () -> new ConsentScopeTelemetryEvent(
                "evt-1", "ENFORCE_SCOPE", "c-1", "tpp-1", "ix-1", VALID_TRACEPARENT, "",
                ConsentScopeEnforcementDecision.Outcome.GRANTED, "CONSENT_SCOPE_GRANTED",
                ConsentEnforcementFailureCategory.NONE, false, 200, -1L, "aud-1", "hash-1", BASE_TIME
        ));
    }

    @Test
    void recordsClassifiedMetricsLatencyP95AndCriticalHealthOnAuditChainTampering() {
        Consent consent = consentService.authorizeConsent(
                consentService.createConsent("accounts balances", Duration.ofHours(1)).consentId());
        ConsentTokenContext token = ConsentTokenContext.authenticated(
                "tpp-obs-01",
                Set.of("openfinance:accounts.read", "accounts", "balances", "payments"),
                consent.consentId(),
                BASE_TIME.plusSeconds(600),
                true
        );

        // 1. Granted scope check + balance check + account not found
        service.enforceScope(consent.consentId(), "balances", token, "ix-obs-1", 1L, VALID_TRACEPARENT);
        service.enforceAndReadBalances(consent.consentId(), "OPF-ACC-001", token, "ix-obs-2", 1L, VALID_TRACEPARENT);
        assertThrows(AispAccountNotFoundException.class, () ->
                service.enforceAndReadBalances(consent.consentId(), "OPF-ACC-MISSING", token, "ix-obs-404", 1L, VALID_TRACEPARENT));

        // 2. Scope violation + CAS conflict + atomic revocation
        ConsentScopeEnforcementException denied = assertThrows(ConsentScopeEnforcementException.class, () ->
                service.enforceScope(consent.consentId(), "payments", token, "ix-obs-deny", 1L, VALID_TRACEPARENT));
        assertEquals(ConsentEnforcementFailureCategory.SCOPE_VIOLATION, denied.failureCategory());
        assertFalse(denied.retryable());
        assertEquals(VALID_TRACEPARENT, denied.traceparent());
        assertEquals("4bf92f3577b34da6a3ce929d0e0e4736", denied.traceId());

        ConsentScopeConcurrencyConflictException conflict = assertThrows(ConsentScopeConcurrencyConflictException.class, () ->
                service.enforceScope(consent.consentId(), "balances", token, "ix-obs-cas", 0L, VALID_TRACEPARENT));
        assertEquals(ConsentEnforcementFailureCategory.CONCURRENCY_CONFLICT, conflict.failureCategory());
        assertTrue(conflict.retryable());
        assertEquals("4bf92f3577b34da6a3ce929d0e0e4736", conflict.traceId());

        EnforceConsentScopeUseCase.RevocationResult rev = service.revokeConsent(
                consent.consentId(), 1L, token, "ix-obs-rev", VALID_TRACEPARENT);
        assertEquals(2L, rev.consentVersion());

        ConsentObservabilitySnapshot snapshot = service.getObservabilityDiagnostics();
        assertEquals(ConsentObservabilitySnapshot.HEALTH_HEALTHY, snapshot.healthStatus());
        assertTrue(snapshot.auditChainVerified());
        assertEquals(7L, snapshot.totalRequests());
        assertEquals(4L, snapshot.grantedCount());
        assertEquals(3L, snapshot.deniedCount());
        assertEquals(1L, snapshot.conflictCount());
        assertEquals(1L, snapshot.revocationCount());
        assertTrue(snapshot.maxLatencyMicros() >= snapshot.p95LatencyMicros());
        assertEquals(1L, snapshot.reasonCodeCounts().get("ACCOUNT_NOT_FOUND"));
        assertEquals(1L, snapshot.reasonCodeCounts().get("CONSENT_SCOPE_INSUFFICIENT"));
        assertEquals(1L, snapshot.reasonCodeCounts().get("CONSENT_VERSION_CONFLICT"));
        assertEquals(1L, snapshot.reasonCodeCounts().get("CONSENT_REVOKED_ATOMIC"));
        assertEquals(3, snapshot.recentFailures().size());

        List<ConsentScopeTelemetryEvent> consentFailures = service.getRecentFailures(consent.consentId(), 2);
        assertEquals(2, consentFailures.size());
        assertEquals("CONSENT_SCOPE_INSUFFICIENT", consentFailures.get(0).reasonCode());
        assertEquals("CONSENT_VERSION_CONFLICT", consentFailures.get(1).reasonCode());

        // Tampered audit chain forces CRITICAL health immediately
        ConsentScopeAuditPort tamperedAuditPort = new ConsentScopeAuditPort() {
            @Override
            public ConsentScopeAuditEntry append(
                    String auditId, String consentId, String clientId, String interactionId,
                    ConsentScopeEnforcementDecision.Outcome outcome, String reasonCode,
                    String requestedScope, String grantedScope, Instant recordedAt
            ) {
                return auditAdapter.append(auditId, consentId, clientId, interactionId, outcome,
                        reasonCode, requestedScope, grantedScope, recordedAt);
            }

            @Override
            public List<ConsentScopeAuditEntry> findByConsentId(String consentId) {
                return auditAdapter.findByConsentId(consentId);
            }

            @Override
            public List<ConsentScopeAuditEntry> findAll() {
                return auditAdapter.findAll();
            }

            @Override
            public boolean verifyChainIntegrity() {
                return false;
            }
        };
        ConsentScopeEnforcementService tamperedService = new ConsentScopeEnforcementService(
                consentRepository,
                new InMemoryAispDataAdapter(),
                tamperedAuditPort,
                observabilityAdapter,
                Clock.fixed(BASE_TIME, ZoneOffset.UTC),
                true,
                10,
                0.50d,
                4
        );
        ConsentObservabilitySnapshot criticalSnapshot = tamperedService.getObservabilityDiagnostics();
        assertEquals(ConsentObservabilitySnapshot.HEALTH_CRITICAL, criticalSnapshot.healthStatus());
        assertFalse(criticalSnapshot.auditChainVerified());
    }

    @Test
    void enforcesKillSwitchBoundsNoopPortAndSinkFailureIsolation() {
        // Kill switch disabled fails closed on diagnostics queries while keeping enforcement working
        Consent consent = consentService.authorizeConsent(
                consentService.createConsent("accounts balances", Duration.ofHours(1)).consentId());
        ConsentTokenContext token = ConsentTokenContext.authenticated(
                "tpp-ks-01",
                Set.of("accounts", "balances"),
                consent.consentId(),
                BASE_TIME.plusSeconds(600),
                true
        );

        ConsentScopeEnforcementService disabledService = new ConsentScopeEnforcementService(
                consentRepository,
                new InMemoryAispDataAdapter(),
                auditAdapter,
                observabilityAdapter,
                Clock.fixed(BASE_TIME, ZoneOffset.UTC),
                false,
                10,
                0.25d,
                4
        );
        EnforceConsentScopeUseCase.EnforcedScopeResult res = disabledService.enforceScope(
                consent.consentId(), "balances", token, "ix-ks-1", 1L, VALID_TRACEPARENT);
        assertEquals(ConsentScopeEnforcementDecision.Outcome.GRANTED, res.decision().outcome());
        ConsentObservabilityDisabledException disabledEx = assertThrows(
                ConsentObservabilityDisabledException.class,
                disabledService::getObservabilityDiagnostics
        );
        assertEquals("CONSENT_OBSERVABILITY_DISABLED", disabledEx.reasonCode());
        assertThrows(ConsentObservabilityDisabledException.class,
                () -> disabledService.getRecentFailures(consent.consentId(), 5));

        // Out-of-bounds maxItems and blank consentId fail closed
        assertThrows(IllegalArgumentException.class, () -> service.getRecentFailures(consent.consentId(), 0));
        assertThrows(IllegalArgumentException.class, () -> service.getRecentFailures(consent.consentId(), 11));
        assertThrows(IllegalArgumentException.class, () -> service.getRecentFailures(" ", 5));

        // Invalid constructor bounds fail fast
        assertThrows(IllegalArgumentException.class, () -> new ConsentScopeEnforcementService(
                consentRepository, new InMemoryAispDataAdapter(), auditAdapter, observabilityAdapter,
                Clock.fixed(BASE_TIME, ZoneOffset.UTC), true, 0, 0.25d, 4));
        assertThrows(IllegalArgumentException.class, () -> new ConsentScopeEnforcementService(
                consentRepository, new InMemoryAispDataAdapter(), auditAdapter, observabilityAdapter,
                Clock.fixed(BASE_TIME, ZoneOffset.UTC), true, 501, 0.25d, 4));
        assertThrows(IllegalArgumentException.class, () -> new ConsentScopeEnforcementService(
                consentRepository, new InMemoryAispDataAdapter(), auditAdapter, observabilityAdapter,
                Clock.fixed(BASE_TIME, ZoneOffset.UTC), true, 10, 1.5d, 4));
        assertThrows(IllegalArgumentException.class, () -> new ConsentScopeEnforcementService(
                consentRepository, new InMemoryAispDataAdapter(), auditAdapter, observabilityAdapter,
                Clock.fixed(BASE_TIME, ZoneOffset.UTC), true, 10, 0.25d, 0));

        // No-op port behaves deterministically for legacy 4-arg callers
        ConsentScopeObservabilityPort noop = ConsentScopeObservabilityPort.noop();
        ConsentScopeEnforcementService legacyService = new ConsentScopeEnforcementService(
                consentRepository, new InMemoryAispDataAdapter(), auditAdapter, Clock.fixed(BASE_TIME, ZoneOffset.UTC));
        ConsentObservabilitySnapshot noopSnap = legacyService.getObservabilityDiagnostics();
        assertEquals(ConsentObservabilitySnapshot.HEALTH_HEALTHY, noopSnap.healthStatus());
        assertEquals(0L, noopSnap.totalRequests());
        assertTrue(noop.recentFailuresForConsent(consent.consentId(), 5).isEmpty());

        // 5-arg constructor defaults cleanly
        ConsentScopeEnforcementService fiveArg = new ConsentScopeEnforcementService(
                consentRepository, new InMemoryAispDataAdapter(), auditAdapter,
                new InMemoryConsentScopeObservabilityAdapter(), Clock.fixed(BASE_TIME, ZoneOffset.UTC));
        fiveArg.enforceScope(consent.consentId(), "balances", token, "ix-5arg");
        assertEquals(1L, fiveArg.getObservabilityDiagnostics().grantedCount());
    }

    @Test
    void enforcesBoundedLatencyWindowRingBufferIoBudgetAndConfigValidation() throws IOException {
        // Exercise bounded circular latency window (> 1024 samples) and ring-buffer cap
        Consent consent = consentService.authorizeConsent(
                consentService.createConsent("accounts balances", Duration.ofHours(1)).consentId());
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
        InMemoryConsentScopeObservabilityAdapter boundedObs = new InMemoryConsentScopeObservabilityAdapter(10);
        ConsentScopeEnforcementService boundedService = new ConsentScopeEnforcementService(
                countingRepo,
                new InMemoryAispDataAdapter(),
                new InMemoryConsentScopeAuditAdapter(),
                boundedObs,
                Clock.fixed(BASE_TIME, ZoneOffset.UTC),
                true,
                10,
                0.90d,
                4
        );
        ConsentTokenContext token = ConsentTokenContext.authenticated(
                "tpp-io-147",
                Set.of("accounts", "balances", "payments"),
                consent.consentId(),
                BASE_TIME.plusSeconds(600),
                true
        );

        long startNanos = System.nanoTime();
        for (int i = 0; i < 64; i++) {
            boundedService.enforceScope(consent.consentId(), "balances", token, "ix-io-ok-" + i, 1L, VALID_TRACEPARENT);
        }
        for (int i = 0; i < 20; i++) {
            assertThrows(ConsentScopeEnforcementException.class, () ->
                    boundedService.enforceScope(consent.consentId(), "payments", token, "ix-io-deny", 1L, VALID_TRACEPARENT));
        }
        long elapsedMs = (System.nanoTime() - startNanos) / 1_000_000L;
        assertEquals(84, repoReads.get());
        assertTrue(elapsedMs <= 500L, "Burst exceeded 500 ms budget: " + elapsedMs + " ms");
        assertEquals(10, boundedService.getObservabilityDiagnostics().recentFailures().size());

        // Push > 1050 deterministic telemetry events into a fresh adapter to verify circular latency buffer wrap
        InMemoryConsentScopeObservabilityAdapter wrapObs = new InMemoryConsentScopeObservabilityAdapter(10);
        for (int i = 0; i < 1050; i++) {
            wrapObs.record(new ConsentScopeTelemetryEvent(
                    "evt-wrap-" + i, "ENFORCE_SCOPE", consent.consentId(), "tpp-wrap", "ix-wrap",
                    VALID_TRACEPARENT, "", ConsentScopeEnforcementDecision.Outcome.GRANTED,
                    "CONSENT_SCOPE_GRANTED", ConsentEnforcementFailureCategory.NONE, false, 200,
                    i + 1L, "aud-" + i, "hash-" + i, BASE_TIME
            ));
        }
        ConsentObservabilitySnapshot wrapped = wrapObs.snapshot(10, true, 0.90d, 4, 0L, BASE_TIME);
        assertTrue(wrapped.p95LatencyMicros() >= 995L);
        assertEquals(1050L, wrapped.maxLatencyMicros());

        // Static check: zero filesystem scans in request paths
        for (String rel : List.of(
                "src/main/java/com/xbank/opf/party/application/service/ConsentScopeEnforcementService.java",
                "src/main/java/com/xbank/opf/party/infrastructure/adapter/in/web/ConsentScopeEnforcementController.java",
                "src/main/java/com/xbank/opf/party/infrastructure/adapter/out/telemetry/InMemoryConsentScopeObservabilityAdapter.java"
        )) {
            String src = Files.readString(Path.of(rel), StandardCharsets.UTF_8);
            assertFalse(src.contains("Files.walk"));
            assertFalse(src.contains("Files.list"));
            assertFalse(src.contains("java.io.File"));
        }

        // Twelve-Factor config validation for opf.consent-observability.*
        new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(ValidationAutoConfiguration.class))
                .withUserConfiguration(PropsConfig.class)
                .withPropertyValues(
                        "opf.consent-observability.max-recent-failures=0",
                        "opf.consent-observability.alert-denial-rate-threshold=1.5"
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
                        "opf.consent-observability.enabled=true",
                        "opf.consent-observability.max-recent-failures=25",
                        "opf.consent-observability.alert-denial-rate-threshold=0.30",
                        "opf.consent-observability.min-alert-samples=5"
                )
                .run(ctx -> {
                    assertNull(ctx.getStartupFailure());
                    PartyModuleProperties props = ctx.getBean(PartyModuleProperties.class);
                    assertTrue(props.getConsentObservability().isEnabled());
                    assertEquals(25, props.getConsentObservability().getMaxRecentFailures());
                    assertEquals(0.30d, props.getConsentObservability().getAlertDenialRateThreshold());
                    assertEquals(5, props.getConsentObservability().getMinAlertSamples());

                    PartyCapacityConfig capacityConfig = new PartyCapacityConfig();
                    EnforceConsentScopeUseCase wired = capacityConfig.enforceConsentScopeUseCase(
                            consentRepository,
                            new InMemoryAispDataAdapter(),
                            auditAdapter,
                            new InMemoryConsentScopeObservabilityAdapter(),
                            props
                    );
                    assertEquals(ConsentObservabilitySnapshot.HEALTH_HEALTHY,
                            wired.getObservabilityDiagnostics().healthStatus());
                });
    }

    @Configuration
    @EnableConfigurationProperties(PartyModuleProperties.class)
    static class PropsConfig {
    }
}
