package com.xbank.opf.party.infrastructure.bdd;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.xbank.opf.party.application.port.in.EnforceConsentScopeUseCase;
import com.xbank.opf.party.application.service.ConsentManagementService;
import com.xbank.opf.party.application.service.ConsentScopeEnforcementService;
import com.xbank.opf.party.domain.model.AispAccount;
import com.xbank.opf.party.domain.model.AispBalance;
import com.xbank.opf.party.domain.model.AispTransaction;
import com.xbank.opf.party.domain.model.Consent;
import com.xbank.opf.party.domain.model.ConsentEnforcementFailureCategory;
import com.xbank.opf.party.domain.model.ConsentScopeEnforcementException;
import com.xbank.opf.party.domain.model.ConsentScopeIdempotencyConflictException;
import com.xbank.opf.party.domain.model.ConsentScopeIdempotencyRecord;
import com.xbank.opf.party.domain.model.ConsentStatus;
import com.xbank.opf.party.domain.model.ConsentTokenContext;
import com.xbank.opf.party.domain.port.out.AispDataPort;
import com.xbank.opf.party.domain.port.out.ConsentRepositoryPort;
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
 * Domain-specific executable Cucumber step definitions for OPF-149 consent scope idempotency,
 * canonical payload fingerprinting, client isolation, fail-closed post-revocation checks,
 * TTL expiry, and bounded LRU I/O budget gates.
 */
public class Opf149ConsentScopeIdempotencyStepDefinitions {

    private static final Instant BASE_TIME = Instant.parse("2027-01-02T15:00:00Z");

    private InMemoryConsentRepository consentRepository;
    private ConsentManagementService consentService;
    private InMemoryConsentScopeAuditAdapter auditAdapter;
    private InMemoryConsentScopeObservabilityAdapter observabilityAdapter;
    private InMemoryConsentScopeIdempotencyAdapter idempotencyAdapter;
    private AtomicInteger balanceReads;
    private ConsentScopeEnforcementService enforcementService;
    private Consent consentOne;
    private Consent consentTwo;
    private ConsentTokenContext tppOneToken;
    private ConsentTokenContext tppTwoToken;
    private int configuredMaxEntries;
    private long configuredTtlSeconds;

    private EnforceConsentScopeUseCase.EnforcedBalanceResult firstBalance;
    private EnforceConsentScopeUseCase.EnforcedBalanceResult retryBalance;
    private EnforceConsentScopeUseCase.RevocationResult firstRevoke;
    private EnforceConsentScopeUseCase.RevocationResult retryRevoke;

    private ConsentScopeIdempotencyConflictException scopeConflictEx;
    private ConsentScopeIdempotencyConflictException operationConflictEx;
    private String committedConflictKey;

    private Optional<ConsentScopeIdempotencyRecord> crossClientLookup;
    private ConsentScopeEnforcementException postRevokeBalanceRetryEx;
    private EnforceConsentScopeUseCase.EnforcedScopeResult postTtlFirstResult;
    private EnforceConsentScopeUseCase.EnforcedScopeResult postTtlFreshResult;

    private AtomicInteger ioReadCounter;
    private int ioTotalRequests;
    private long ioElapsedMillis;

    private Instant scenarioBaseTime;

    @Given("an idempotent Open Finance consent service with max entries {int} and TTL {long} seconds")
    public void givenIdempotentConsentService(int maxEntries, long ttlSeconds) {
        configuredMaxEntries = maxEntries;
        configuredTtlSeconds = ttlSeconds;
        scenarioBaseTime = Instant.now();
        consentRepository = new InMemoryConsentRepository();
        consentService = new ConsentManagementService(consentRepository, 30L);
        auditAdapter = new InMemoryConsentScopeAuditAdapter();
        observabilityAdapter = new InMemoryConsentScopeObservabilityAdapter();
        idempotencyAdapter = new InMemoryConsentScopeIdempotencyAdapter(maxEntries);
        balanceReads = new AtomicInteger();
        InMemoryAispDataAdapter delegateAisp = new InMemoryAispDataAdapter();
        AispDataPort countingAisp = new AispDataPort() {
            @Override
            public List<AispAccount> findAccounts(int limit) {
                return delegateAisp.findAccounts(limit);
            }

            @Override
            public Optional<AispAccount> findAccountById(String accountId) {
                return delegateAisp.findAccountById(accountId);
            }

            @Override
            public List<AispBalance> findBalances(String accountId, int limit) {
                balanceReads.incrementAndGet();
                return delegateAisp.findBalances(accountId, limit);
            }

            @Override
            public List<AispTransaction> findTransactions(String accountId, int limit) {
                return delegateAisp.findTransactions(accountId, limit);
            }
        };
        enforcementService = new ConsentScopeEnforcementService(
                consentRepository,
                countingAisp,
                auditAdapter,
                observabilityAdapter,
                idempotencyAdapter,
                Clock.fixed(scenarioBaseTime, ZoneOffset.UTC),
                true,
                50,
                0.25d,
                4,
                true,
                Duration.ofSeconds(ttlSeconds),
                false
        );
        consentOne = consentService.authorizeConsent(
                consentService.createConsent("accounts balances", Duration.ofHours(2)).consentId());
        consentTwo = consentService.authorizeConsent(
                consentService.createConsent("accounts balances", Duration.ofHours(2)).consentId());
        tppOneToken = ConsentTokenContext.authenticated(
                "tpp-opf-149-alpha",
                Set.of("openfinance:accounts.read", "accounts", "balances"),
                consentOne.consentId(),
                scenarioBaseTime.plus(Duration.ofHours(4)),
                true
        );
        tppTwoToken = ConsentTokenContext.authenticated(
                "tpp-opf-149-beta",
                Set.of("openfinance:accounts.read", "accounts", "balances"),
                consentOne.consentId(),
                scenarioBaseTime.plus(Duration.ofHours(4)),
                true
        );
        scopeConflictEx = null;
        operationConflictEx = null;
        postRevokeBalanceRetryEx = null;
    }

    @When("an authorised balance read and an atomic revocation are each retried with identical Idempotency-Key headers")
    public void whenBalanceAndRevocationAreRetried() {
        firstBalance = enforcementService.enforceAndReadBalances(
                consentOne.consentId(), "OPF-ACC-001", tppOneToken, "ix-149-r1", 1L, null, "idem-bal-01");
        retryBalance = enforcementService.enforceAndReadBalances(
                consentOne.consentId(), "OPF-ACC-001", tppOneToken, "ix-149-r2", 1L, null, "idem-bal-01");
        firstRevoke = enforcementService.revokeConsent(
                consentOne.consentId(), 1L, tppOneToken, "ix-149-r3", null, "idem-rev-01");
        retryRevoke = enforcementService.revokeConsent(
                consentOne.consentId(), 1L, tppOneToken, "ix-149-r4", null, "idem-rev-01");
    }

    @Then("both retries return deterministic idempotent replays with zero duplicate balance reads, consent version {long}, and verified SHA-256 audit integrity")
    public void thenBothRetriesReturnDeterministicReplays(long expectedRevokedVersion) {
        assertFalse(firstBalance.idempotentReplay());
        assertTrue(retryBalance.idempotentReplay());
        assertEquals(firstBalance.auditEntry().auditId(), retryBalance.originalAuditId());
        assertEquals(firstBalance.balances(), retryBalance.balances());
        assertEquals(1, balanceReads.get());

        assertFalse(firstRevoke.idempotentReplay());
        assertTrue(retryRevoke.idempotentReplay());
        assertEquals(ConsentStatus.REVOKED, retryRevoke.status());
        assertEquals(expectedRevokedVersion, firstRevoke.consentVersion());
        assertEquals(expectedRevokedVersion, retryRevoke.consentVersion());
        assertEquals(firstRevoke.auditEntry().auditId(), retryRevoke.originalAuditId());
        assertEquals(expectedRevokedVersion, consentRepository.findById(consentOne.consentId()).orElseThrow().version());
        assertTrue(enforcementService.verifyAuditIntegrity());
    }

    @When("a client commits a balance enforcement under key {string} and reuses the same key for a different scope or revocation")
    public void whenClientReusesKeyWithDifferentPayload(String key) {
        committedConflictKey = key;
        enforcementService.enforceScope(
                consentOne.consentId(), "balances", tppOneToken, "ix-149-c1", 1L, null, key);
        try {
            enforcementService.enforceScope(
                    consentOne.consentId(), "accounts", tppOneToken, "ix-149-c2", 1L, null, key);
        } catch (ConsentScopeIdempotencyConflictException ex) {
            scopeConflictEx = ex;
        }
        try {
            enforcementService.revokeConsent(
                    consentOne.consentId(), 1L, tppOneToken, "ix-149-c3", null, key);
        } catch (ConsentScopeIdempotencyConflictException ex) {
            operationConflictEx = ex;
        }
    }

    @Then("the conflicting reuse fails closed with {string}, category {string}, non-retryable, and zero state corruption")
    public void thenConflictingReuseFailsClosed(String expectedReason, String expectedCategory) {
        assertNotNull(scopeConflictEx);
        assertEquals(expectedReason, scopeConflictEx.reasonCode());
        assertEquals(ConsentEnforcementFailureCategory.valueOf(expectedCategory), scopeConflictEx.failureCategory());
        assertFalse(scopeConflictEx.retryable());
        assertNotEquals(scopeConflictEx.expectedFingerprint(), scopeConflictEx.actualFingerprint());

        assertNotNull(operationConflictEx);
        assertEquals(expectedReason, operationConflictEx.reasonCode());
        assertEquals(ConsentEnforcementFailureCategory.valueOf(expectedCategory), operationConflictEx.failureCategory());
        assertFalse(operationConflictEx.retryable());

        Consent unchanged = consentRepository.findById(consentOne.consentId()).orElseThrow();
        assertEquals(ConsentStatus.AUTHORISED, unchanged.status());
        assertEquals(1L, unchanged.version());
        assertEquals("balances", idempotencyAdapter
                .find("tpp-opf-149-alpha", committedConflictKey, scenarioBaseTime)
                .orElseThrow()
                .requestedScope());
        assertTrue(enforcementService.verifyAuditIntegrity());
    }

    @When("another client reuses the same key, a consent is revoked before a balance retry, and a committed key expires past TTL")
    public void whenIsolationPostRevokeAndTtlExecute() {
        // 1. Alpha commits balance read on consentOne
        enforcementService.enforceAndReadBalances(
                consentOne.consentId(), "OPF-ACC-001", tppOneToken, "ix-149-iso-1", 1L, null, "idem-shared-key");
        // Beta cannot read Alpha's idempotency record, and Beta's own call under same key is isolated
        crossClientLookup = enforcementService.getIdempotencyRecord(
                consentOne.consentId(), "idem-shared-key", tppTwoToken);
        EnforceConsentScopeUseCase.EnforcedScopeResult betaCommit = enforcementService.enforceScope(
                consentOne.consentId(), "accounts", tppTwoToken, "ix-149-iso-2", 1L, null, "idem-shared-key");
        assertFalse(betaCommit.idempotentReplay());

        // 2. Revoke consentOne, then Alpha retries balance read -> must fail closed CONSENT_REVOKED
        enforcementService.revokeConsent(
                consentOne.consentId(), 1L, tppOneToken, "ix-149-iso-rev", null, "idem-iso-rev");
        try {
            enforcementService.enforceAndReadBalances(
                    consentOne.consentId(), "OPF-ACC-001", tppOneToken, "ix-149-iso-retry", 1L, null, "idem-shared-key");
        } catch (ConsentScopeEnforcementException ex) {
            postRevokeBalanceRetryEx = ex;
        }

        // 3. Commit key on consentTwo at BASE_TIME, advance clock past TTL -> fresh execution (idempotentReplay=false)
        ConsentTokenContext consentTwoToken = ConsentTokenContext.authenticated(
                "tpp-opf-149-alpha",
                Set.of("openfinance:accounts.read", "accounts", "balances"),
                consentTwo.consentId(),
                scenarioBaseTime.plus(Duration.ofHours(4)),
                true
        );
        postTtlFirstResult = enforcementService.enforceScope(
                consentTwo.consentId(), "balances", consentTwoToken, "ix-149-ttl-1", 1L, null, "idem-ttl-key");
        ConsentScopeEnforcementService afterTtlService = new ConsentScopeEnforcementService(
                consentRepository,
                new InMemoryAispDataAdapter(),
                auditAdapter,
                observabilityAdapter,
                idempotencyAdapter,
                Clock.fixed(scenarioBaseTime.plusSeconds(configuredTtlSeconds + 5L), ZoneOffset.UTC),
                true,
                50,
                0.25d,
                4,
                true,
                Duration.ofSeconds(configuredTtlSeconds),
                false
        );
        postTtlFreshResult = afterTtlService.enforceScope(
                consentTwo.consentId(), "balances", consentTwoToken, "ix-149-ttl-2", 1L, null, "idem-ttl-key");
    }

    @Then("cross-client lookup is isolated, post-revocation balance replay fails closed with {string}, and expired keys cleanly re-execute")
    public void thenIsolationPostRevokeAndTtlHold(String expectedPostRevokeReason) {
        assertTrue(crossClientLookup.isEmpty(), "Other client must never see another client's idempotency record");
        assertNotNull(postRevokeBalanceRetryEx);
        assertEquals(expectedPostRevokeReason, postRevokeBalanceRetryEx.reasonCode());
        assertFalse(postTtlFirstResult.idempotentReplay());
        assertFalse(postTtlFreshResult.idempotentReplay());
        assertNotEquals(postTtlFirstResult.auditEntry().auditId(), postTtlFreshResult.auditEntry().auditId());
        assertTrue(enforcementService.verifyAuditIntegrity());
    }

    @When("{int} unique keys and {int} concurrent identical revocation retries execute under the bounded repository IO probe")
    public void whenBoundedCapacityAndConcurrentRevocationExecute(int uniqueKeys, int concurrentRetries) throws Exception {
        ioReadCounter = new AtomicInteger();
        ioTotalRequests = uniqueKeys + concurrentRetries;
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
                idempotencyAdapter,
                Clock.fixed(scenarioBaseTime, ZoneOffset.UTC),
                true,
                50,
                0.90d,
                4,
                true,
                Duration.ofSeconds(configuredTtlSeconds),
                false
        );

        long startNanos = System.nanoTime();
        for (int i = 0; i < uniqueKeys; i++) {
            EnforceConsentScopeUseCase.EnforcedScopeResult res = enforcementService.enforceScope(
                    consentOne.consentId(), "balances", tppOneToken, "ix-io-u-" + i, 1L, null, "idem-io-uniq-" + i);
            assertFalse(res.idempotentReplay());
        }

        ConsentTokenContext consentTwoToken = ConsentTokenContext.authenticated(
                "tpp-opf-149-alpha",
                Set.of("openfinance:accounts.read", "accounts", "balances"),
                consentTwo.consentId(),
                scenarioBaseTime.plus(Duration.ofHours(4)),
                true
        );
        CountDownLatch gate = new CountDownLatch(1);
        List<Future<EnforceConsentScopeUseCase.RevocationResult>> futures = new ArrayList<>();
        try (ExecutorService pool = Executors.newVirtualThreadPerTaskExecutor()) {
            for (int i = 0; i < concurrentRetries; i++) {
                final String ix = "ix-io-rev-" + i;
                futures.add(pool.submit(() -> {
                    gate.await();
                    return enforcementService.revokeConsent(
                            consentTwo.consentId(), 1L, consentTwoToken, ix, null, "idem-io-concurrent-rev");
                }));
            }
            gate.countDown();
            int freshCount = 0;
            int replayCount = 0;
            for (Future<EnforceConsentScopeUseCase.RevocationResult> f : futures) {
                EnforceConsentScopeUseCase.RevocationResult res = f.get();
                assertEquals(ConsentStatus.REVOKED, res.status());
                assertEquals(2L, res.consentVersion());
                if (res.idempotentReplay()) {
                    replayCount++;
                } else {
                    freshCount++;
                }
            }
            assertEquals(1, freshCount, "Exactly one concurrent revocation must execute the CAS mutation");
            assertEquals(concurrentRetries - 1, replayCount, "All other concurrent retries must replay atomically");
        }
        ioElapsedMillis = (System.nanoTime() - startNanos) / 1_000_000L;
    }

    @Then("retained idempotency entries remain capped at {int}, repository reads stay at most {int} per request with zero filesystem scans, and burst completes within {long} ms")
    public void thenBoundedLruAndIoBudgetHold(int maxEntries, int maxReadsPerRequest, long maxLatencyMs) throws IOException {
        assertTrue(idempotencyAdapter.size() <= maxEntries,
                "Expected <= " + maxEntries + " retained entries, got " + idempotencyAdapter.size());
        assertTrue(
                ioReadCounter.get() <= ioTotalRequests * maxReadsPerRequest,
                "Expected <= " + (ioTotalRequests * maxReadsPerRequest) + " reads, got " + ioReadCounter.get()
        );
        assertTrue(
                ioElapsedMillis <= maxLatencyMs,
                "Expected burst <= " + maxLatencyMs + " ms, got " + ioElapsedMillis + " ms"
        );
        for (String rel : List.of(
                "src/main/java/com/xbank/opf/party/application/service/ConsentScopeEnforcementService.java",
                "src/main/java/com/xbank/opf/party/infrastructure/adapter/in/web/ConsentScopeEnforcementController.java",
                "src/main/java/com/xbank/opf/party/infrastructure/adapter/out/persistence/InMemoryConsentScopeIdempotencyAdapter.java"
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
