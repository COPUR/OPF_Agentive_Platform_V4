package com.xbank.opf.party.infrastructure.bdd;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.xbank.opf.party.application.port.in.EnforceConsentScopeUseCase;
import com.xbank.opf.party.application.service.ConsentManagementService;
import com.xbank.opf.party.application.service.ConsentScopeEnforcementService;
import com.xbank.opf.party.domain.model.Consent;
import com.xbank.opf.party.domain.model.ConsentEnforcementFailureCategory;
import com.xbank.opf.party.domain.model.ConsentObservabilitySnapshot;
import com.xbank.opf.party.domain.model.ConsentScopeConcurrencyConflictException;
import com.xbank.opf.party.domain.model.ConsentScopeEnforcementDecision;
import com.xbank.opf.party.domain.model.ConsentScopeEnforcementException;
import com.xbank.opf.party.domain.model.ConsentScopeTelemetryEvent;
import com.xbank.opf.party.domain.model.ConsentTokenContext;
import com.xbank.opf.party.domain.port.out.ConsentRepositoryPort;
import com.xbank.opf.party.domain.port.out.ConsentScopeObservabilityPort;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryAispDataAdapter;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryConsentRepository;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryConsentScopeAuditAdapter;
import com.xbank.opf.party.infrastructure.adapter.out.telemetry.InMemoryConsentScopeObservabilityAdapter;
import io.cucumber.java.en.Given;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;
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

/**
 * Domain-specific executable Cucumber step definitions for OPF-147 consent scope observability,
 * failure classification, W3C traceparent correlation, telemetry sink isolation, and I/O budget gates.
 */
public class Opf147ConsentScopeObservabilityStepDefinitions {

    private static final Instant BASE_TIME = Instant.parse("2027-01-02T11:00:00Z");

    private InMemoryConsentRepository consentRepository;
    private ConsentManagementService consentService;
    private InMemoryConsentScopeAuditAdapter auditAdapter;
    private InMemoryConsentScopeObservabilityAdapter observabilityAdapter;
    private ConsentScopeEnforcementService enforcementService;
    private Consent authorisedConsent;
    private Consent narrowConsent;
    private ConsentTokenContext validToken;

    private double configuredAlertThreshold;
    private int configuredMaxRecentFailures;

    private ConsentScopeEnforcementException sinkDeniedException;
    private EnforceConsentScopeUseCase.EnforcedScopeResult sinkGrantedResult;

    private int totalIoRequests;
    private AtomicInteger ioReadCounter;
    private long ioElapsedMillis;

    @Given("an observable Open Finance consent service with alert denial threshold {double} and max recent failures {int}")
    public void givenObservableConsentService(double alertThreshold, int maxRecentFailures) {
        Clock clock = Clock.fixed(BASE_TIME, ZoneOffset.UTC);
        configuredAlertThreshold = alertThreshold;
        configuredMaxRecentFailures = maxRecentFailures;
        consentRepository = new InMemoryConsentRepository();
        consentService = new ConsentManagementService(consentRepository, clock, Duration.ofMinutes(30));
        auditAdapter = new InMemoryConsentScopeAuditAdapter();
        observabilityAdapter = new InMemoryConsentScopeObservabilityAdapter();
        enforcementService = new ConsentScopeEnforcementService(
                consentRepository,
                new InMemoryAispDataAdapter(),
                auditAdapter,
                observabilityAdapter,
                clock,
                true,
                maxRecentFailures,
                alertThreshold,
                4
        );
        authorisedConsent = consentService.authorizeConsent(
                consentService.createConsent("accounts balances", Duration.ofMinutes(30)).consentId());
        narrowConsent = consentService.authorizeConsent(
                consentService.createConsent("accounts", Duration.ofMinutes(10)).consentId());
        validToken = ConsentTokenContext.authenticated(
                "tpp-opf-147",
                Set.of("openfinance:accounts.read", "accounts", "balances", "payments"),
                authorisedConsent.consentId(),
                BASE_TIME.plus(Duration.ofHours(1)),
                true
        );
        sinkDeniedException = null;
        sinkGrantedResult = null;
    }

    @When("an authorised balance scope check succeeds with traceparent {string} and a payments overreach fails with sensitive client header")
    public void whenAuthorisedAndSensitiveOverreachExecute(String traceparent) {
        EnforceConsentScopeUseCase.EnforcedBalanceResult ok = enforcementService.enforceAndReadBalances(
                authorisedConsent.consentId(),
                "OPF-ACC-001",
                validToken,
                "ix-147-bdd-ok",
                authorisedConsent.version(),
                traceparent
        );
        assertEquals(ConsentScopeEnforcementDecision.Outcome.GRANTED, ok.decision().outcome());

        ConsentTokenContext sensitiveToken = ConsentTokenContext.authenticated(
                "Bearer sensitive-client-header-probe",
                Set.of("openfinance:accounts.read", "payments"),
                authorisedConsent.consentId(),
                BASE_TIME.plus(Duration.ofHours(1)),
                true
        );
        try {
            enforcementService.enforceScope(
                    authorisedConsent.consentId(),
                    "payments",
                    sensitiveToken,
                    "ix-147-bdd-deny",
                    authorisedConsent.version(),
                    traceparent
            );
        } catch (ConsentScopeEnforcementException ex) {
            assertEquals("CONSENT_SCOPE_INSUFFICIENT", ex.reasonCode());
        }
    }

    @Then("the operational diagnostics snapshot reports status {string} with {long} granted, {long} denied, traceId {string}, and redacted sensitive client values")
    public void thenDiagnosticsSnapshotReportsHealthyAndRedacted(
            String expectedHealth,
            long expectedGranted,
            long expectedDenied,
            String expectedTraceId
    ) {
        ConsentObservabilitySnapshot snapshot = enforcementService.getObservabilityDiagnostics();
        assertEquals(expectedHealth, snapshot.healthStatus());
        assertTrue(snapshot.auditChainVerified());
        assertEquals(expectedGranted, snapshot.grantedCount());
        assertEquals(expectedDenied, snapshot.deniedCount());
        assertEquals(1, snapshot.recentFailures().size());

        ConsentScopeTelemetryEvent failure = snapshot.recentFailures().get(0);
        assertEquals(expectedTraceId, failure.traceId());
        assertEquals("[REDACTED]", failure.clientId());
        assertFalse(failure.clientId().contains("Bearer"));
        assertEquals(ConsentEnforcementFailureCategory.SCOPE_VIOLATION, failure.failureCategory());
    }

    @When("scope overreach, expired consent, and stale version conflict denials occur across {int} enforcement requests")
    public void whenClassifiedDenialsOccur(int totalRequests) {
        assertEquals(4, totalRequests);
        // 1. Granted request
        enforcementService.enforceScope(
                authorisedConsent.consentId(), "balances", validToken, "ix-147-mix-1", authorisedConsent.version(), null);

        // 2. Scope overreach -> SCOPE_VIOLATION
        ConsentTokenContext narrowToken = ConsentTokenContext.authenticated(
                "tpp-opf-147",
                Set.of("accounts", "balances"),
                narrowConsent.consentId(),
                BASE_TIME.plus(Duration.ofHours(1)),
                true
        );
        try {
            enforcementService.enforceScope(
                    narrowConsent.consentId(), "balances", narrowToken, "ix-147-mix-2", narrowConsent.version(), null);
        } catch (ConsentScopeEnforcementException ex) {
            assertEquals(ConsentEnforcementFailureCategory.SCOPE_VIOLATION, ex.failureCategory());
        }

        // 3. Stale version conflict -> CONCURRENCY_CONFLICT
        try {
            enforcementService.enforceScope(
                    authorisedConsent.consentId(), "balances", validToken, "ix-147-mix-3", 0L, null);
        } catch (ConsentScopeConcurrencyConflictException ex) {
            assertEquals(ConsentEnforcementFailureCategory.CONCURRENCY_CONFLICT, ex.failureCategory());
            assertTrue(ex.retryable());
        }

        // 4. Expired consent -> CONSENT_STATE_FAILURE
        ConsentScopeEnforcementService laterService = new ConsentScopeEnforcementService(
                consentRepository,
                new InMemoryAispDataAdapter(),
                auditAdapter,
                observabilityAdapter,
                Clock.fixed(BASE_TIME.plus(Duration.ofMinutes(20)), ZoneOffset.UTC),
                true,
                configuredMaxRecentFailures,
                configuredAlertThreshold,
                4
        );
        try {
            laterService.enforceScope(
                    narrowConsent.consentId(), "accounts", narrowToken, "ix-147-mix-4", null, null);
        } catch (ConsentScopeEnforcementException ex) {
            assertEquals(ConsentEnforcementFailureCategory.CONSENT_STATE_FAILURE, ex.failureCategory());
            assertFalse(ex.retryable());
        }
    }

    @Then("diagnostics report status {string} with classified failure categories {string}, {string}, and {string} and verified SHA-256 audit integrity")
    public void thenDiagnosticsReportDegradedWithCategories(
            String expectedHealth,
            String cat1,
            String cat2,
            String cat3
    ) {
        ConsentObservabilitySnapshot snapshot = enforcementService.getObservabilityDiagnostics();
        assertEquals(expectedHealth, snapshot.healthStatus());
        assertTrue(snapshot.auditChainVerified());
        assertEquals(4L, snapshot.totalRequests());
        assertEquals(1L, snapshot.grantedCount());
        assertEquals(3L, snapshot.deniedCount());
        assertEquals(1L, snapshot.conflictCount());
        assertTrue(snapshot.denialRate() >= configuredAlertThreshold);
        assertEquals(1L, snapshot.failureCategoryCounts().get(cat1));
        assertEquals(1L, snapshot.failureCategoryCounts().get(cat2));
        assertEquals(1L, snapshot.failureCategoryCounts().get(cat3));
    }

    @Given("an observable Open Finance consent service whose telemetry sink fails on record")
    public void givenFailingTelemetrySinkService() {
        Clock clock = Clock.fixed(BASE_TIME, ZoneOffset.UTC);
        consentRepository = new InMemoryConsentRepository();
        consentService = new ConsentManagementService(consentRepository, clock, Duration.ofMinutes(30));
        auditAdapter = new InMemoryConsentScopeAuditAdapter();
        observabilityAdapter = new InMemoryConsentScopeObservabilityAdapter();
        ConsentScopeObservabilityPort failingPort = new ConsentScopeObservabilityPort() {
            @Override
            public void record(ConsentScopeTelemetryEvent event) {
                throw new IllegalStateException("OTLP sink unreachable");
            }

            @Override
            public ConsentObservabilitySnapshot snapshot(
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
            public List<ConsentScopeTelemetryEvent> recentFailuresForConsent(String consentId, int maxItems) {
                return observabilityAdapter.recentFailuresForConsent(consentId, maxItems);
            }
        };
        enforcementService = new ConsentScopeEnforcementService(
                consentRepository,
                new InMemoryAispDataAdapter(),
                auditAdapter,
                failingPort,
                clock,
                true,
                50,
                0.25d,
                4
        );
        authorisedConsent = consentService.authorizeConsent(
                consentService.createConsent("accounts balances", Duration.ofMinutes(30)).consentId());
        validToken = ConsentTokenContext.authenticated(
                "tpp-opf-147-sink",
                Set.of("accounts", "balances", "payments"),
                authorisedConsent.consentId(),
                BASE_TIME.plus(Duration.ofHours(1)),
                true
        );
    }

    @When("an out-of-scope request and a valid balance request are evaluated")
    public void whenOutOfScopeAndValidEvaluatedUnderFailingSink() {
        try {
            enforcementService.enforceScope(
                    authorisedConsent.consentId(), "payments", validToken, "ix-147-sink-deny", 1L, null);
        } catch (ConsentScopeEnforcementException ex) {
            sinkDeniedException = ex;
        }
        sinkGrantedResult = enforcementService.enforceScope(
                authorisedConsent.consentId(), "balances", validToken, "ix-147-sink-ok", 1L, null);
    }

    @Then("the out-of-scope request still fails closed with {string}, the valid request succeeds, and diagnostics report status {string} with {long} sink failures")
    public void thenSinkFailureIsolatedAndObservable(
            String expectedReason,
            String expectedHealth,
            long expectedSinkFailures
    ) {
        assertNotNull(sinkDeniedException);
        assertEquals(expectedReason, sinkDeniedException.reasonCode());
        assertNotNull(sinkGrantedResult);
        assertEquals(ConsentScopeEnforcementDecision.Outcome.GRANTED, sinkGrantedResult.decision().outcome());

        ConsentObservabilitySnapshot snapshot = enforcementService.getObservabilityDiagnostics();
        assertEquals(expectedHealth, snapshot.healthStatus());
        assertEquals(expectedSinkFailures, snapshot.telemetrySinkFailures());
        assertTrue(snapshot.auditChainVerified());
    }

    @When("{int} consent scope enforcements and {int} scope denials execute under the bounded repository IO probe")
    public void whenBurstExecutesUnderIoProbe(int grantedCount, int deniedCount) {
        totalIoRequests = grantedCount + deniedCount;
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
        enforcementService = new ConsentScopeEnforcementService(
                countingRepo,
                new InMemoryAispDataAdapter(),
                auditAdapter,
                observabilityAdapter,
                Clock.fixed(BASE_TIME, ZoneOffset.UTC),
                true,
                configuredMaxRecentFailures,
                configuredAlertThreshold,
                4
        );

        long startNanos = System.nanoTime();
        for (int i = 0; i < grantedCount; i++) {
            EnforceConsentScopeUseCase.EnforcedBalanceResult res = enforcementService.enforceAndReadBalances(
                    authorisedConsent.consentId(), "OPF-ACC-001", validToken, "ix-147-io-ok-" + i, 1L, null);
            assertEquals(ConsentScopeEnforcementDecision.Outcome.GRANTED, res.decision().outcome());
        }
        for (int i = 0; i < deniedCount; i++) {
            try {
                enforcementService.enforceScope(
                        authorisedConsent.consentId(), "payments", validToken, "ix-147-io-deny-" + i, 1L, null);
            } catch (ConsentScopeEnforcementException ex) {
                assertEquals("CONSENT_SCOPE_INSUFFICIENT", ex.reasonCode());
            }
        }
        ioElapsedMillis = (System.nanoTime() - startNanos) / 1_000_000L;
    }

    @Then("recent failure diagnostics remain capped at {int} entries, repository reads stay at most {int} per request with zero filesystem scans, and burst completes within {long} ms")
    public void thenBoundedRingBufferAndIoBudgetHold(int maxRecentFailures, int maxReadsPerRequest, long maxLatencyMs)
            throws IOException {
        ConsentObservabilitySnapshot snapshot = enforcementService.getObservabilityDiagnostics();
        assertEquals(maxRecentFailures, snapshot.recentFailures().size());
        assertEquals(maxRecentFailures, enforcementService.getRecentFailures(authorisedConsent.consentId(), maxRecentFailures).size());
        assertTrue(
                ioReadCounter.get() <= totalIoRequests * maxReadsPerRequest,
                "Expected <= " + (totalIoRequests * maxReadsPerRequest) + " reads, got " + ioReadCounter.get()
        );
        assertTrue(
                ioElapsedMillis <= maxLatencyMs,
                "Expected burst <= " + maxLatencyMs + " ms, got " + ioElapsedMillis + " ms"
        );
        for (String rel : List.of(
                "src/main/java/com/xbank/opf/party/application/service/ConsentScopeEnforcementService.java",
                "src/main/java/com/xbank/opf/party/infrastructure/adapter/in/web/ConsentScopeEnforcementController.java",
                "src/main/java/com/xbank/opf/party/infrastructure/adapter/out/telemetry/InMemoryConsentScopeObservabilityAdapter.java"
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
