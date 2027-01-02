package com.xbank.opf.party.infrastructure.bdd;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.xbank.opf.party.application.port.in.EnforceConsentScopeUseCase;
import com.xbank.opf.party.application.service.ConsentManagementService;
import com.xbank.opf.party.application.service.ConsentScopeEnforcementService;
import com.xbank.opf.party.domain.model.Consent;
import com.xbank.opf.party.domain.model.ConsentScopeAuditEntry;
import com.xbank.opf.party.domain.model.ConsentScopeConcurrencyConflictException;
import com.xbank.opf.party.domain.model.ConsentScopeEnforcementDecision;
import com.xbank.opf.party.domain.model.ConsentScopeEnforcementException;
import com.xbank.opf.party.domain.model.ConsentStatus;
import com.xbank.opf.party.domain.model.ConsentTokenContext;
import com.xbank.opf.party.domain.port.out.ConsentRepositoryPort;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryAispDataAdapter;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryConsentRepository;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryConsentScopeAuditAdapter;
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
 * Domain-specific executable Cucumber step definitions for OPF-139 consent concurrency,
 * optimistic CAS conflict handling, atomic revocation linearizability, and I/O budget gates.
 */
public class Opf139ConsentScopeConcurrencyStepDefinitions {

    private InMemoryConsentRepository consentRepository;
    private ConsentManagementService consentService;
    private InMemoryConsentScopeAuditAdapter auditAdapter;
    private ConsentScopeEnforcementService enforcementService;
    private Consent authorisedConsent;
    private ConsentTokenContext validToken;

    private int raceReaderCount;
    private AtomicInteger raceGrantedCount;
    private AtomicInteger raceDeniedCount;
    private EnforceConsentScopeUseCase.RevocationResult revocationResult;
    private ConsentScopeConcurrencyConflictException capturedConflict;

    private int ioBurstCount;
    private AtomicInteger ioReadCounter;
    private long ioElapsedMillis;

    @Given("an authorised Open Finance consent at version {long} with scopes {string}")
    public void givenAuthorisedConsentAtVersion(long expectedVersion, String scopes) {
        consentRepository = new InMemoryConsentRepository();
        consentService = new ConsentManagementService(consentRepository, 60L);
        auditAdapter = new InMemoryConsentScopeAuditAdapter();
        enforcementService = new ConsentScopeEnforcementService(
                consentRepository,
                new InMemoryAispDataAdapter(),
                auditAdapter,
                Clock.systemUTC()
        );
        Consent created = consentService.createConsent(scopes, Duration.ofMinutes(30));
        authorisedConsent = consentService.authorizeConsent(created.consentId());
        assertEquals(expectedVersion, authorisedConsent.version());
        validToken = ConsentTokenContext.authenticated(
                "tpp-opf-139",
                Set.of("openfinance:accounts.read", "accounts", "balances"),
                authorisedConsent.consentId(),
                Instant.now().plusSeconds(600),
                true
        );
        revocationResult = null;
        capturedConflict = null;
        ioReadCounter = new AtomicInteger();
        ioElapsedMillis = 0L;
    }

    @When("{int} concurrent scope enforcement calls race against an atomic revocation at version {long}")
    public void whenConcurrentScopeEnforcementsRaceAgainstRevocation(int workers, long revokeVersion) throws Exception {
        raceReaderCount = workers;
        raceGrantedCount = new AtomicInteger();
        raceDeniedCount = new AtomicInteger();
        CountDownLatch gate = new CountDownLatch(1);
        try (ExecutorService pool = Executors.newFixedThreadPool(workers + 1)) {
            List<Future<?>> readers = new ArrayList<>();
            for (int i = 0; i < workers; i++) {
                final String interactionId = "ix-bdd-race-" + i;
                readers.add(pool.submit(() -> {
                    gate.await();
                    try {
                        enforcementService.enforceScope(
                                authorisedConsent.consentId(), "balances", validToken, interactionId);
                        raceGrantedCount.incrementAndGet();
                    } catch (ConsentScopeEnforcementException ex) {
                        assertEquals("CONSENT_REVOKED", ex.reasonCode());
                        raceDeniedCount.incrementAndGet();
                    }
                    return null;
                }));
            }
            Future<EnforceConsentScopeUseCase.RevocationResult> revoker = pool.submit(() -> {
                gate.await();
                return enforcementService.revokeConsent(
                        authorisedConsent.consentId(), revokeVersion, validToken, "ix-bdd-rev");
            });
            gate.countDown();
            revocationResult = revoker.get();
            for (Future<?> reader : readers) {
                reader.get();
            }
        }
    }

    @Then("the consent reaches version {long} in status {string} with zero post-revocation grants and a verified SHA-256 audit chain")
    public void thenConsentReachesRevokedVersionLinearizably(long expectedFinalVersion, String expectedStatus) {
        assertNotNull(revocationResult);
        assertEquals(ConsentStatus.valueOf(expectedStatus), revocationResult.status());
        assertEquals(expectedFinalVersion, revocationResult.consentVersion());
        assertEquals(raceReaderCount, raceGrantedCount.get() + raceDeniedCount.get());

        Consent persisted = consentRepository.findById(authorisedConsent.consentId()).orElseThrow();
        assertEquals(ConsentStatus.valueOf(expectedStatus), persisted.status());
        assertEquals(expectedFinalVersion, persisted.version());
        assertTrue(enforcementService.verifyAuditIntegrity());

        List<ConsentScopeAuditEntry> trail = enforcementService.getAuditTrail(authorisedConsent.consentId());
        assertEquals(raceReaderCount + 1, trail.size());
        boolean revocationSeen = false;
        for (ConsentScopeAuditEntry entry : trail) {
            if ("CONSENT_REVOKED_ATOMIC".equals(entry.reasonCode())) {
                assertFalse(revocationSeen);
                revocationSeen = true;
            } else if (revocationSeen) {
                assertEquals(ConsentScopeEnforcementDecision.Outcome.DENIED, entry.outcome());
                assertEquals("CONSENT_REVOKED", entry.reasonCode());
            } else {
                assertEquals(ConsentScopeEnforcementDecision.Outcome.GRANTED, entry.outcome());
            }
        }
        assertTrue(revocationSeen);
    }

    @When("a scope enforcement request arrives with stale expected version {long}")
    public void whenStaleExpectedVersionRequestArrives(long staleVersion) {
        try {
            enforcementService.enforceScope(
                    authorisedConsent.consentId(), "balances", validToken, "ix-bdd-stale", staleVersion);
        } catch (ConsentScopeConcurrencyConflictException ex) {
            capturedConflict = ex;
        }
    }

    @Then("the request is rejected fail-closed with conflict reason {string} and version {long} stays intact")
    public void thenRejectedFailClosedWithConflict(String expectedReason, long expectedCurrentVersion) {
        assertNotNull(capturedConflict);
        assertEquals(expectedReason, capturedConflict.reasonCode());
        assertEquals(expectedCurrentVersion, capturedConflict.actualVersion());
        assertEquals(64, capturedConflict.entryHash().length());
        Consent persisted = consentRepository.findById(authorisedConsent.consentId()).orElseThrow();
        assertEquals(ConsentStatus.AUTHORISED, persisted.status());
        assertEquals(expectedCurrentVersion, persisted.version());
        assertTrue(enforcementService.verifyAuditIntegrity());
    }

    @When("{int} concurrent balance scope checks execute under the bounded repository IO probe")
    public void whenConcurrentBalanceChecksExecuteUnderIoProbe(int count) throws Exception {
        ioBurstCount = count;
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
        ConsentScopeEnforcementService probedService = new ConsentScopeEnforcementService(
                countingRepo,
                new InMemoryAispDataAdapter(),
                new InMemoryConsentScopeAuditAdapter(),
                Clock.systemUTC()
        );
        CountDownLatch gate = new CountDownLatch(1);
        long startNanos = System.nanoTime();
        try (ExecutorService pool = Executors.newFixedThreadPool(8)) {
            List<Future<EnforceConsentScopeUseCase.EnforcedBalanceResult>> futures = new ArrayList<>();
            for (int i = 0; i < count; i++) {
                final String interactionId = "ix-bdd-io-" + i;
                futures.add(pool.submit(() -> {
                    gate.await();
                    return probedService.enforceAndReadBalances(
                            authorisedConsent.consentId(),
                            "OPF-ACC-001",
                            validToken,
                            interactionId,
                            authorisedConsent.version()
                    );
                }));
            }
            gate.countDown();
            for (Future<EnforceConsentScopeUseCase.EnforcedBalanceResult> future : futures) {
                EnforceConsentScopeUseCase.EnforcedBalanceResult res = future.get();
                assertEquals(ConsentScopeEnforcementDecision.Outcome.GRANTED, res.decision().outcome());
                assertFalse(res.balances().isEmpty());
            }
        }
        ioElapsedMillis = (System.nanoTime() - startNanos) / 1_000_000L;
    }

    @Then("each request performs at most {int} repository read with zero filesystem scans and completes within {long} ms")
    public void thenIoBudgetGateIsSatisfied(int maxReadsPerRequest, long maxLatencyMs) throws IOException {
        assertTrue(
                ioReadCounter.get() <= ioBurstCount * maxReadsPerRequest,
                "Expected at most " + (ioBurstCount * maxReadsPerRequest) + " reads, observed " + ioReadCounter.get()
        );
        assertTrue(
                ioElapsedMillis <= maxLatencyMs,
                "Expected concurrent burst within " + maxLatencyMs + " ms, observed " + ioElapsedMillis + " ms"
        );
        Path serviceSrc = Path.of("src/main/java/com/xbank/opf/party/application/service/ConsentScopeEnforcementService.java");
        Path controllerSrc = Path.of("src/main/java/com/xbank/opf/party/infrastructure/adapter/in/web/ConsentScopeEnforcementController.java");
        for (Path source : List.of(serviceSrc, controllerSrc)) {
            assertTrue(Files.isRegularFile(source), "Missing source file: " + source);
            String body = Files.readString(source, StandardCharsets.UTF_8);
            assertFalse(body.contains("Files.walk"), source + " must not perform Files.walk scans");
            assertFalse(body.contains("Files.list"), source + " must not perform Files.list scans");
            assertFalse(body.contains("java.io.File"), source + " must not perform java.io.File scans");
        }
    }
}
