package com.xbank.opf.party.infrastructure.bdd;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.xbank.opf.party.application.service.ConsentManagementService;
import com.xbank.opf.party.application.service.ConsentScopeEnforcementService;
import com.xbank.opf.party.domain.model.Consent;
import com.xbank.opf.party.domain.model.ConsentAuditQueryDisabledException;
import com.xbank.opf.party.domain.model.ConsentScopeAuditEntry;
import com.xbank.opf.party.domain.model.ConsentScopeAuditPage;
import com.xbank.opf.party.domain.model.ConsentScopeAuditQuery;
import com.xbank.opf.party.domain.model.ConsentScopeAuditVerificationReport;
import com.xbank.opf.party.domain.model.ConsentScopeEnforcementDecision;
import com.xbank.opf.party.domain.model.ConsentScopeEnforcementException;
import com.xbank.opf.party.domain.model.ConsentTokenContext;
import com.xbank.opf.party.domain.port.out.ConsentRepositoryPort;
import com.xbank.opf.party.domain.port.out.ConsentScopeAuditPort;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryAispDataAdapter;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryConsentRepository;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryConsentScopeAuditAdapter;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryConsentScopeIdempotencyAdapter;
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
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Executable Cucumber step definitions for OPF-152 consent scope audit trail: anchored bounded
 * retention, tamper-pinpointing cryptographic verification, filtered cursor pagination, kill switch,
 * and Layer 1 I/O budget gates.
 */
public class Opf152ConsentScopeAuditStepDefinitions {

    private static final String VALID_TRACEPARENT = "00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01";

    private InMemoryConsentRepository consentRepository;
    private ConsentManagementService consentService;
    private InMemoryConsentScopeAuditAdapter auditAdapter;
    private ConsentScopeEnforcementService enforcementService;
    private Consent consentOne;
    private Consent consentTwo;
    private ConsentTokenContext tokenOne;
    private ConsentTokenContext tokenTwo;
    private int configuredMaxEntries;
    private int configuredMaxQueryItems;
    private Instant scenarioBaseTime;

    private ConsentScopeAuditVerificationReport verificationReport;
    private ConsentScopeAuditPage grantedPage1;
    private ConsentScopeAuditPage grantedPage2;
    private ConsentScopeAuditPage interactionFilteredPage;
    private IllegalArgumentException outOfBoundsQueryEx;
    private ConsentAuditQueryDisabledException queryDisabledEx;
    private int auditSizeBeforeDisabledWrite;
    private int auditSizeAfterDisabledWrite;

    private AtomicInteger repoReadsDuringQueries;
    private long ioElapsedMillis;

    @Given("a consent scope audit trail service with max retained entries {int} and max query items {int}")
    public void givenConsentAuditService(int maxEntries, int maxQueryItems) {
        configuredMaxEntries = maxEntries;
        configuredMaxQueryItems = maxQueryItems;
        scenarioBaseTime = Instant.now();
        consentRepository = new InMemoryConsentRepository();
        consentService = new ConsentManagementService(consentRepository, 30L);
        auditAdapter = new InMemoryConsentScopeAuditAdapter(maxEntries);
        enforcementService = new ConsentScopeEnforcementService(
                consentRepository,
                new InMemoryAispDataAdapter(),
                auditAdapter,
                new InMemoryConsentScopeObservabilityAdapter(),
                new InMemoryConsentScopeIdempotencyAdapter(64),
                Clock.fixed(scenarioBaseTime, ZoneOffset.UTC),
                true,
                50,
                0.25d,
                4,
                true,
                Duration.ofHours(1),
                false,
                true,
                maxQueryItems
        );
        consentOne = consentService.authorizeConsent(
                consentService.createConsent("accounts balances", Duration.ofHours(2)).consentId());
        consentTwo = consentService.authorizeConsent(
                consentService.createConsent("accounts", Duration.ofHours(2)).consentId());
        tokenOne = ConsentTokenContext.authenticated(
                "tpp-152-a",
                Set.of("openfinance:accounts.read", "accounts", "balances"),
                consentOne.consentId(),
                scenarioBaseTime.plus(Duration.ofHours(4)),
                true
        );
        tokenTwo = ConsentTokenContext.authenticated(
                "tpp-152-b",
                Set.of("openfinance:accounts.read", "accounts", "balances"),
                consentTwo.consentId(),
                scenarioBaseTime.plus(Duration.ofHours(4)),
                true
        );
        verificationReport = null;
        outOfBoundsQueryEx = null;
        queryDisabledEx = null;
    }

    @When("{int} consent scope enforcement transitions execute across granted and denied outcomes")
    public void whenTransitionsExecuteAcrossOutcomes(int count) {
        for (int i = 1; i <= count; i++) {
            if (i % 2 == 1) {
                enforcementService.enforceScope(
                        consentOne.consentId(), "balances", tokenOne, "ix-152-hc-" + i, 1L, VALID_TRACEPARENT, null);
            } else {
                try {
                    enforcementService.enforceScope(
                            consentTwo.consentId(), "balances", tokenTwo, "ix-152-hc-" + i, 1L, VALID_TRACEPARENT, null);
                } catch (ConsentScopeEnforcementException ignored) {
                    // Expected fail-closed denial recorded to audit chain.
                }
            }
        }
        verificationReport = enforcementService.verifyAuditTrail(consentOne.consentId(), VALID_TRACEPARENT);
    }

    @Then("retained audit entries remain capped at {int}, anchor sequence advances past evicted entries, and cryptographic verification passes with head sequence {long}")
    public void thenAnchoredRetentionPreservesHashChain(int maxRetained, long expectedHeadSequence) {
        assertEquals(maxRetained, auditAdapter.retainedSize());
        assertNotNull(verificationReport);
        assertTrue(verificationReport.chainVerified());
        assertEquals(maxRetained, verificationReport.totalEntriesVerified());
        assertEquals(expectedHeadSequence, verificationReport.headSequence());
        assertTrue(verificationReport.anchorSequence() > 0L);
        assertNotEquals(ConsentScopeAuditEntry.GENESIS_HASH, verificationReport.anchorPreviousHash());
        assertNull(verificationReport.firstBrokenSequence());
    }

    @Given("a tampered consent scope audit chain where entry sequence {long} has a mutated reasonCode")
    public void givenTamperedAuditChain(long tamperedSeq) {
        scenarioBaseTime = Instant.now();
        consentRepository = new InMemoryConsentRepository();
        consentService = new ConsentManagementService(consentRepository, 30L);
        consentOne = consentService.authorizeConsent(
                consentService.createConsent("accounts balances", Duration.ofHours(2)).consentId());

        ConsentScopeAuditEntry e1 = ConsentScopeAuditEntry.create(
                1L, "aud-152-t1", consentOne.consentId(), "tpp-152", "ix-t1",
                ConsentScopeEnforcementDecision.Outcome.GRANTED, "CONSENT_SCOPE_GRANTED",
                "balances", "accounts balances", ConsentScopeAuditEntry.GENESIS_HASH, scenarioBaseTime);
        ConsentScopeAuditEntry e2Valid = ConsentScopeAuditEntry.create(
                2L, "aud-152-t2", consentOne.consentId(), "tpp-152", "ix-t2",
                ConsentScopeEnforcementDecision.Outcome.GRANTED, "CONSENT_SCOPE_GRANTED",
                "accounts", "accounts balances", e1.entryHash(), scenarioBaseTime.plusSeconds(1));
        ConsentScopeAuditEntry e2Tampered = new ConsentScopeAuditEntry(
                tamperedSeq, e2Valid.auditId(), e2Valid.consentId(), e2Valid.clientId(), e2Valid.interactionId(),
                e2Valid.outcome(), "TAMPERED_REASON_CODE", e2Valid.requestedScope(), e2Valid.grantedScope(),
                e2Valid.previousHash(), e2Valid.entryHash(), e2Valid.recordedAt());
        ConsentScopeAuditEntry e3 = ConsentScopeAuditEntry.create(
                3L, "aud-152-t3", consentOne.consentId(), "tpp-152", "ix-t3",
                ConsentScopeEnforcementDecision.Outcome.GRANTED, "CONSENT_SCOPE_GRANTED",
                "balances", "accounts balances", e2Valid.entryHash(), scenarioBaseTime.plusSeconds(2));
        List<ConsentScopeAuditEntry> entries = List.of(e1, e2Tampered, e3);

        ConsentScopeAuditPort tamperedPort = new ConsentScopeAuditPort() {
            @Override
            public ConsentScopeAuditEntry append(
                    String auditId, String consentId, String clientId, String interactionId,
                    ConsentScopeEnforcementDecision.Outcome outcome, String reasonCode,
                    String requestedScope, String grantedScope, Instant recordedAt
            ) {
                return e3;
            }

            @Override
            public List<ConsentScopeAuditEntry> findByConsentId(String consentId) {
                return entries;
            }

            @Override
            public List<ConsentScopeAuditEntry> findAll() {
                return entries;
            }

            @Override
            public boolean verifyChainIntegrity() {
                return verifyIntegrityReport(null, scenarioBaseTime).chainVerified();
            }
        };

        enforcementService = new ConsentScopeEnforcementService(
                consentRepository,
                new InMemoryAispDataAdapter(),
                tamperedPort,
                new InMemoryConsentScopeObservabilityAdapter(),
                new InMemoryConsentScopeIdempotencyAdapter(64),
                Clock.fixed(scenarioBaseTime.plusSeconds(5), ZoneOffset.UTC),
                true,
                50,
                0.25d,
                4,
                true,
                Duration.ofHours(1),
                false,
                true,
                50
        );
    }

    @When("the cryptographic audit trail verification report is requested for the consent")
    public void whenVerificationReportRequested() {
        verificationReport = enforcementService.verifyAuditTrail(consentOne.consentId(), VALID_TRACEPARENT);
    }

    @Then("verification fails closed with chainVerified false, firstBrokenSequence {long}, and explicit integrity failure detail")
    public void thenVerificationPinpointsTamper(long expectedBrokenSeq) {
        assertNotNull(verificationReport);
        assertFalse(verificationReport.chainVerified());
        assertEquals(expectedBrokenSeq, verificationReport.firstBrokenSequence());
        assertFalse(verificationReport.failureDetail().isBlank());
    }

    @When("granted and denied transitions are queried by outcome, interactionId, and cursor afterSequence and when the audit query kill switch is disabled")
    public void whenBoundedQueriesAndKillSwitchExecute() {
        for (int i = 1; i <= 5; i++) {
            enforcementService.enforceScope(
                    consentOne.consentId(), "balances", tokenOne, "ix-152-g-" + i, 1L, VALID_TRACEPARENT, null);
        }
        try {
            enforcementService.enforceScope(
                    consentOne.consentId(), "payments", tokenOne, "ix-152-d-1", 1L, VALID_TRACEPARENT, null);
        } catch (ConsentScopeEnforcementException ignored) {
            // Expected denied entry.
        }

        grantedPage1 = enforcementService.queryAuditTrail(
                new ConsentScopeAuditQuery(
                        consentOne.consentId(), ConsentScopeEnforcementDecision.Outcome.GRANTED, null, null, 3),
                VALID_TRACEPARENT);
        long cursor = grantedPage1.entries().get(grantedPage1.entries().size() - 1).sequence();
        grantedPage2 = enforcementService.queryAuditTrail(
                new ConsentScopeAuditQuery(
                        consentOne.consentId(), ConsentScopeEnforcementDecision.Outcome.GRANTED, null, cursor, 3),
                VALID_TRACEPARENT);
        interactionFilteredPage = enforcementService.queryAuditTrail(
                new ConsentScopeAuditQuery(consentOne.consentId(), null, "ix-152-d-1", null, 3),
                VALID_TRACEPARENT);

        try {
            enforcementService.queryAuditTrail(
                    new ConsentScopeAuditQuery(consentOne.consentId(), null, null, null, configuredMaxQueryItems + 1),
                    VALID_TRACEPARENT);
        } catch (IllegalArgumentException ex) {
            outOfBoundsQueryEx = ex;
        }

        ConsentScopeEnforcementService disabledQueryService = new ConsentScopeEnforcementService(
                consentRepository,
                new InMemoryAispDataAdapter(),
                auditAdapter,
                new InMemoryConsentScopeObservabilityAdapter(),
                new InMemoryConsentScopeIdempotencyAdapter(64),
                Clock.fixed(scenarioBaseTime, ZoneOffset.UTC),
                true,
                50,
                0.25d,
                4,
                true,
                Duration.ofHours(1),
                false,
                false,
                configuredMaxQueryItems
        );
        auditSizeBeforeDisabledWrite = auditAdapter.retainedSize();
        disabledQueryService.enforceScope(
                consentOne.consentId(), "accounts", tokenOne, "ix-152-write-while-disabled", 1L, VALID_TRACEPARENT, null);
        auditSizeAfterDisabledWrite = auditAdapter.retainedSize();
        try {
            disabledQueryService.queryAuditTrail(
                    new ConsentScopeAuditQuery(consentOne.consentId(), null, null, null, 2), VALID_TRACEPARENT);
        } catch (ConsentAuditQueryDisabledException ex) {
            queryDisabledEx = ex;
        }
    }

    @Then("filtered pages respect cursor order and truncation flags, out-of-bounds limits fail closed, and audit writes continue unbroken while queries return disabled")
    public void thenBoundedQueriesAndKillSwitchHold() {
        assertEquals(3, grantedPage1.entries().size());
        assertEquals(5, grantedPage1.totalMatching());
        assertTrue(grantedPage1.truncated());

        assertEquals(2, grantedPage2.entries().size());
        assertFalse(grantedPage2.truncated());
        assertTrue(grantedPage2.entries().get(0).sequence() > grantedPage1.entries().get(2).sequence());

        assertEquals(1, interactionFilteredPage.entries().size());
        assertEquals(ConsentScopeEnforcementDecision.Outcome.DENIED,
                interactionFilteredPage.entries().get(0).outcome());

        assertNotNull(outOfBoundsQueryEx);
        assertEquals(auditSizeBeforeDisabledWrite + 1, auditSizeAfterDisabledWrite);
        assertNotNull(queryDisabledEx);
        assertEquals("CONSENT_AUDIT_QUERY_DISABLED", queryDisabledEx.reasonCode());
        assertTrue(auditAdapter.verifyChainIntegrity());
    }

    @When("{int} enforcement transitions and {int} concurrent filtered audit queries and verifications execute under the bounded repository IO probe")
    public void whenBoundedAuditBurstExecutesUnderIoProbe(int transitions, int concurrentQueries) throws Exception {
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
        enforcementService = new ConsentScopeEnforcementService(
                countingRepo,
                new InMemoryAispDataAdapter(),
                auditAdapter,
                new InMemoryConsentScopeObservabilityAdapter(),
                new InMemoryConsentScopeIdempotencyAdapter(64),
                Clock.fixed(scenarioBaseTime, ZoneOffset.UTC),
                true,
                50,
                0.90d,
                4,
                true,
                Duration.ofHours(1),
                false,
                true,
                configuredMaxQueryItems
        );

        long startNanos = System.nanoTime();
        for (int i = 0; i < transitions; i++) {
            enforcementService.enforceScope(
                    consentOne.consentId(), "balances", tokenOne, "ix-152-io-" + i, 1L, VALID_TRACEPARENT, null);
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
                        return enforcementService.verifyAuditTrail(consentOne.consentId(), VALID_TRACEPARENT).chainVerified();
                    }
                    ConsentScopeAuditPage page = enforcementService.queryAuditTrail(
                            new ConsentScopeAuditQuery(
                                    consentOne.consentId(), ConsentScopeEnforcementDecision.Outcome.GRANTED, null, null, 10),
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

    @Then("retained audit entries remain capped at {int}, audit queries execute with zero consent repository reads and zero filesystem scans, and burst completes within {long} ms")
    public void thenAuditIoBudgetHolds(int maxEntries, long maxLatencyMs) throws IOException {
        assertTrue(auditAdapter.retainedSize() <= maxEntries,
                "Expected <= " + maxEntries + " retained entries, got " + auditAdapter.retainedSize());
        assertEquals(0, repoReadsDuringQueries.get(),
                "Audit queries and verifications must perform 0 consent repository reads");
        assertTrue(ioElapsedMillis <= maxLatencyMs,
                "Audit burst exceeded " + maxLatencyMs + " ms budget: " + ioElapsedMillis + " ms");

        for (String rel : List.of(
                "src/main/java/com/xbank/opf/party/application/service/ConsentScopeEnforcementService.java",
                "src/main/java/com/xbank/opf/party/infrastructure/adapter/in/web/ConsentScopeEnforcementController.java",
                "src/main/java/com/xbank/opf/party/infrastructure/adapter/out/persistence/InMemoryConsentScopeAuditAdapter.java"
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
