package com.xbank.opf.party.infrastructure.bdd;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.xbank.opf.party.application.port.in.EnforceConsentScopeUseCase;
import com.xbank.opf.party.application.service.ConsentManagementService;
import com.xbank.opf.party.application.service.ConsentScopeEnforcementService;
import com.xbank.opf.party.domain.model.AispAccount;
import com.xbank.opf.party.domain.model.AispBalance;
import com.xbank.opf.party.domain.model.AispTransaction;
import com.xbank.opf.party.domain.model.Consent;
import com.xbank.opf.party.domain.model.ConsentRecoveryPolicy;
import com.xbank.opf.party.domain.model.ConsentScopeAuditEntry;
import com.xbank.opf.party.domain.model.ConsentScopeEnforcementDecision;
import com.xbank.opf.party.domain.model.ConsentScopeRecoveryUnavailableException;
import com.xbank.opf.party.domain.model.ConsentTokenContext;
import com.xbank.opf.party.domain.model.DownstreamRecoveryStatus;
import com.xbank.opf.party.domain.model.RecoveryCircuitState;
import com.xbank.opf.party.domain.model.TransientDownstreamFailureException;
import com.xbank.opf.party.domain.port.out.AispDataPort;
import com.xbank.opf.party.domain.port.out.ConsentRepositoryPort;
import com.xbank.opf.party.domain.port.out.ConsentScopeAuditPort;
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
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Domain-specific executable Cucumber step definitions for OPF-145 transient downstream recovery,
 * bounded retries, circuit breaker open/half-open transitions, audit fail-closed guarantees, and I/O budget gates.
 */
public class Opf145ConsentScopeRecoveryStepDefinitions {

    private MutableClock clock;
    private InMemoryConsentRepository backingRepo;
    private InMemoryAispDataAdapter backingAisp;
    private InMemoryConsentScopeAuditAdapter backingAudit;
    private ConsentManagementService consentService;
    private ConsentScopeEnforcementService enforcementService;
    private ConsentRecoveryPolicy recoveryPolicy;
    private Consent authorisedConsent;
    private ConsentTokenContext validToken;

    private AtomicInteger repoTransientFailures;
    private AtomicInteger aispTransientFailures;
    private AtomicBoolean repoPersistentOutage;
    private AtomicBoolean auditPersistentOutage;
    private AtomicInteger repoCallCount;
    private AtomicInteger aispCallCount;

    private EnforceConsentScopeUseCase.EnforcedBalanceResult balanceResult;
    private EnforceConsentScopeUseCase.EnforcedScopeResult halfOpenResult;
    private ConsentScopeRecoveryUnavailableException capturedUnavailable;
    private int unauditedGrantsObserved;

    private int ioBurstCount;
    private int maxObservedAttemptsPerRequest;
    private long ioElapsedMillis;

    @Given("an authorised Open Finance consent with scopes {string} under recovery policy maxAttempts {int} threshold {int} openSeconds {long}")
    public void givenAuthorisedConsentUnderRecoveryPolicy(
            String scopes,
            int maxAttempts,
            int threshold,
            long openSeconds
    ) {
        clock = new MutableClock(Instant.parse("2027-01-02T09:00:00Z"));
        backingRepo = new InMemoryConsentRepository();
        backingAisp = new InMemoryAispDataAdapter();
        backingAudit = new InMemoryConsentScopeAuditAdapter();
        consentService = new ConsentManagementService(backingRepo, clock, Duration.ofMinutes(30));
        recoveryPolicy = new ConsentRecoveryPolicy(maxAttempts, threshold, Duration.ofSeconds(openSeconds), 1);

        repoTransientFailures = new AtomicInteger(0);
        aispTransientFailures = new AtomicInteger(0);
        repoPersistentOutage = new AtomicBoolean(false);
        auditPersistentOutage = new AtomicBoolean(false);
        repoCallCount = new AtomicInteger(0);
        aispCallCount = new AtomicInteger(0);
        balanceResult = null;
        halfOpenResult = null;
        capturedUnavailable = null;
        unauditedGrantsObserved = 0;
        ioBurstCount = 0;
        maxObservedAttemptsPerRequest = 0;
        ioElapsedMillis = 0L;

        Consent created = consentService.createConsent(scopes, Duration.ofMinutes(30));
        authorisedConsent = consentService.authorizeConsent(created.consentId());
        validToken = ConsentTokenContext.authenticated(
                "tpp-opf-145",
                Set.of("openfinance:accounts.read", "accounts", "balances"),
                authorisedConsent.consentId(),
                clock.instant().plusSeconds(600),
                true
        );

        ConsentRepositoryPort faultInjectableRepo = new ConsentRepositoryPort() {
            @Override
            public Consent save(Consent consent) {
                return backingRepo.save(consent);
            }

            @Override
            public Optional<Consent> findById(String consentId) {
                repoCallCount.incrementAndGet();
                if (repoPersistentOutage.get() || repoTransientFailures.getAndUpdate(v -> v > 0 ? v - 1 : 0) > 0) {
                    throw new TransientDownstreamFailureException(
                            "CONSENT_REPOSITORY", "Simulated consent repository transient timeout");
                }
                return backingRepo.findById(consentId);
            }

            @Override
            public boolean compareAndSet(Consent updated, long expectedVersion) {
                return backingRepo.compareAndSet(updated, expectedVersion);
            }
        };

        AispDataPort faultInjectableAisp = new AispDataPort() {
            @Override
            public List<AispAccount> findAccounts(int limit) {
                return backingAisp.findAccounts(limit);
            }

            @Override
            public Optional<AispAccount> findAccountById(String accountId) {
                return backingAisp.findAccountById(accountId);
            }

            @Override
            public List<AispBalance> findBalances(String accountId, int limit) {
                aispCallCount.incrementAndGet();
                if (aispTransientFailures.getAndUpdate(v -> v > 0 ? v - 1 : 0) > 0) {
                    throw new TransientDownstreamFailureException(
                            "AISP_DATA_PORT", "Simulated AISP balance read transient failure");
                }
                return backingAisp.findBalances(accountId, limit);
            }

            @Override
            public List<AispTransaction> findTransactions(String accountId, int limit) {
                return backingAisp.findTransactions(accountId, limit);
            }
        };

        ConsentScopeAuditPort faultInjectableAudit = new ConsentScopeAuditPort() {
            @Override
            public ConsentScopeAuditEntry append(
                    String auditId,
                    String consentId,
                    String clientId,
                    String interactionId,
                    ConsentScopeEnforcementDecision.Outcome outcome,
                    String reasonCode,
                    String requestedScope,
                    String grantedScope,
                    Instant recordedAt
            ) {
                if (auditPersistentOutage.get()) {
                    throw new TransientDownstreamFailureException(
                            "CONSENT_AUDIT_PORT", "Simulated compliance audit persistence outage");
                }
                return backingAudit.append(
                        auditId, consentId, clientId, interactionId,
                        outcome, reasonCode, requestedScope, grantedScope, recordedAt);
            }

            @Override
            public List<ConsentScopeAuditEntry> findByConsentId(String consentId) {
                return backingAudit.findByConsentId(consentId);
            }

            @Override
            public List<ConsentScopeAuditEntry> findAll() {
                return backingAudit.findAll();
            }

            @Override
            public boolean verifyChainIntegrity() {
                return backingAudit.verifyChainIntegrity();
            }
        };

        enforcementService = new ConsentScopeEnforcementService(
                faultInjectableRepo,
                faultInjectableAisp,
                faultInjectableAudit,
                clock,
                recoveryPolicy
        );
    }

    @When("the consent repository fails transiently {int} times and the AISP balance port fails transiently {int} time during balance scope enforcement")
    public void whenTransientFailuresOccurDuringBalanceEnforcement(int repoFailures, int aispFailures) {
        repoTransientFailures.set(repoFailures);
        aispTransientFailures.set(aispFailures);
        balanceResult = enforcementService.enforceAndReadBalances(
                authorisedConsent.consentId(),
                "OPF-ACC-001",
                validToken,
                "ix-bdd-rec-01",
                authorisedConsent.version()
        );
    }

    @Then("the balance scope request recovers with outcome {string} with {int} unbroken SHA-256 audit entry and closed circuit breakers")
    public void thenBalanceScopeRequestRecoversCleanly(String expectedOutcome, int expectedAuditEntries) {
        assertNotNull(balanceResult);
        assertEquals(ConsentScopeEnforcementDecision.Outcome.valueOf(expectedOutcome), balanceResult.decision().outcome());
        assertFalse(balanceResult.balances().isEmpty());
        assertTrue(enforcementService.verifyAuditIntegrity());
        List<ConsentScopeAuditEntry> trail = enforcementService.getAuditTrail(authorisedConsent.consentId());
        assertEquals(expectedAuditEntries, trail.size());
        assertEquals(RecoveryCircuitState.CLOSED,
                enforcementService.getRecoveryStatus("CONSENT_REPOSITORY").circuitState());
        assertEquals(RecoveryCircuitState.CLOSED,
                enforcementService.getRecoveryStatus("AISP_DATA_PORT").circuitState());
    }

    @When("the consent repository experiences a persistent outage across {int} enforcement attempts")
    public void whenConsentRepositoryExperiencesPersistentOutage(int attempts) {
        repoPersistentOutage.set(true);
        for (int i = 0; i < attempts; i++) {
            try {
                enforcementService.enforceScope(
                        authorisedConsent.consentId(),
                        "balances",
                        validToken,
                        "ix-bdd-out-" + i,
                        authorisedConsent.version()
                );
            } catch (ConsentScopeRecoveryUnavailableException ex) {
                capturedUnavailable = ex;
            }
        }
    }

    @Then("the circuit breaker for {string} opens and fast-fails with reason {string} using {int} downstream calls")
    public void thenCircuitBreakerOpensAndFastFails(
            String dependencyName,
            String expectedReason,
            int expectedFastFailCalls
    ) {
        DownstreamRecoveryStatus status = enforcementService.getRecoveryStatus(dependencyName);
        assertEquals(RecoveryCircuitState.OPEN, status.circuitState());
        int callsBefore = repoCallCount.get();
        ConsentScopeRecoveryUnavailableException fastFail = null;
        try {
            enforcementService.enforceScope(
                    authorisedConsent.consentId(),
                    "balances",
                    validToken,
                    "ix-bdd-open",
                    authorisedConsent.version()
            );
        } catch (ConsentScopeRecoveryUnavailableException ex) {
            fastFail = ex;
        }
        assertNotNull(fastFail);
        assertEquals(expectedReason, fastFail.reasonCode());
        assertEquals(RecoveryCircuitState.OPEN, fastFail.circuitState());
        assertEquals(expectedFastFailCalls, fastFail.attemptsExecuted());
        assertEquals(expectedFastFailCalls, repoCallCount.get() - callsBefore);
        assertTrue(fastFail.retryAfterSeconds() >= 1L);
    }

    @When("the cooldown clock advances by {long} seconds and the consent repository recovers")
    public void whenCooldownClockAdvancesAndRepoRecovers(long advanceSeconds) {
        clock.advanceSeconds(advanceSeconds);
        repoPersistentOutage.set(false);
        halfOpenResult = enforcementService.enforceScope(
                authorisedConsent.consentId(),
                "balances",
                validToken,
                "ix-bdd-probe",
                authorisedConsent.version()
        );
    }

    @Then("the half-open probe succeeds and closes the circuit breaker for {string} with a verified SHA-256 audit chain")
    public void thenHalfOpenProbeSucceedsAndClosesCircuit(String dependencyName) {
        assertNotNull(halfOpenResult);
        assertEquals(ConsentScopeEnforcementDecision.Outcome.GRANTED, halfOpenResult.decision().outcome());
        DownstreamRecoveryStatus status = enforcementService.getRecoveryStatus(dependencyName);
        assertEquals(RecoveryCircuitState.CLOSED, status.circuitState());
        assertEquals(0, status.consecutiveFailures());
        assertTrue(status.totalRecoveredCalls() >= 1L);
        assertTrue(enforcementService.verifyAuditIntegrity());
    }

    @When("the compliance audit port fails transiently on every append attempt")
    public void whenAuditPortFailsOnEveryAttempt() {
        auditPersistentOutage.set(true);
        try {
            enforcementService.enforceScope(
                    authorisedConsent.consentId(),
                    "balances",
                    validToken,
                    "ix-bdd-aud-fail",
                    authorisedConsent.version()
            );
            unauditedGrantsObserved++;
        } catch (ConsentScopeRecoveryUnavailableException ex) {
            capturedUnavailable = ex;
        }
    }

    @Then("scope enforcement fails closed with reason {string} and zero unaudited grants are emitted")
    public void thenAuditFailureFailsClosedWithZeroUnauditedGrants(String expectedReason) {
        assertNotNull(capturedUnavailable);
        assertEquals(expectedReason, capturedUnavailable.reasonCode());
        assertEquals(0, unauditedGrantsObserved);
        assertEquals(0, backingAudit.findAll().size());
    }

    @When("{int} balance scope checks execute with intermittent single transient failures under the bounded recovery IO probe")
    public void whenBalanceChecksExecuteUnderBoundedRecoveryIoProbe(int requestCount) {
        ioBurstCount = requestCount;
        maxObservedAttemptsPerRequest = 0;
        long startNanos = System.nanoTime();
        for (int i = 0; i < requestCount; i++) {
            int repoBefore = repoCallCount.get();
            int aispBefore = aispCallCount.get();
            if (i % 3 == 0) {
                repoTransientFailures.set(1);
            }
            if (i % 4 == 0) {
                aispTransientFailures.set(1);
            }
            EnforceConsentScopeUseCase.EnforcedBalanceResult res = enforcementService.enforceAndReadBalances(
                    authorisedConsent.consentId(),
                    "OPF-ACC-001",
                    validToken,
                    "ix-bdd-io-" + i,
                    authorisedConsent.version()
            );
            assertEquals(ConsentScopeEnforcementDecision.Outcome.GRANTED, res.decision().outcome());
            int repoAttempts = repoCallCount.get() - repoBefore;
            int aispAttempts = aispCallCount.get() - aispBefore;
            maxObservedAttemptsPerRequest = Math.max(maxObservedAttemptsPerRequest, Math.max(repoAttempts, aispAttempts));
        }
        ioElapsedMillis = (System.nanoTime() - startNanos) / 1_000_000L;
    }

    @Then("every request stays within {int} downstream attempts with zero filesystem scans and completes within {long} ms")
    public void thenBoundedRecoveryIoBudgetIsSatisfied(int maxAttemptsPerDep, long maxLatencyMs) throws IOException {
        assertTrue(ioBurstCount > 0);
        assertTrue(
                maxObservedAttemptsPerRequest <= maxAttemptsPerDep,
                "Expected <= " + maxAttemptsPerDep + " attempts per dependency, observed " + maxObservedAttemptsPerRequest
        );
        assertTrue(
                ioElapsedMillis <= maxLatencyMs,
                "Expected recovery burst within " + maxLatencyMs + " ms, observed " + ioElapsedMillis + " ms"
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

    private static final class MutableClock extends Clock {
        private final AtomicReference<Instant> current;

        private MutableClock(Instant initial) {
            this.current = new AtomicReference<>(initial);
        }

        void advanceSeconds(long seconds) {
            current.updateAndGet(now -> now.plusSeconds(seconds));
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return current.get();
        }
    }
}
