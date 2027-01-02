package com.xbank.opf.party.application.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.xbank.opf.party.application.port.in.EnforceConsentScopeUseCase;
import com.xbank.opf.party.domain.model.AispAccount;
import com.xbank.opf.party.domain.model.AispAccountNotFoundException;
import com.xbank.opf.party.domain.model.AispBalance;
import com.xbank.opf.party.domain.model.AispTransaction;
import com.xbank.opf.party.domain.model.Consent;
import com.xbank.opf.party.domain.model.ConsentRecoveryPolicy;
import com.xbank.opf.party.domain.model.ConsentScopeAuditEntry;
import com.xbank.opf.party.domain.model.ConsentScopeEnforcementDecision;
import com.xbank.opf.party.domain.model.ConsentScopeEnforcementException;
import com.xbank.opf.party.domain.model.ConsentScopeRecoveryUnavailableException;
import com.xbank.opf.party.domain.model.ConsentStatus;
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
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Unit tests for OPF-145 transient downstream failure recovery, bounded retries,
 * circuit breaker CLOSED/OPEN/HALF_OPEN lifecycle, fail-closed audit guarantees, and I/O budget gates.
 */
class ConsentScopeRecoveryTest {

    private static final Instant BASE_TIME = Instant.parse("2027-01-02T09:00:00Z");

    private MutableClock clock;
    private InMemoryConsentRepository backingRepo;
    private InMemoryAispDataAdapter backingAisp;
    private InMemoryConsentScopeAuditAdapter backingAudit;
    private ConsentManagementService consentService;

    @BeforeEach
    void setUp() {
        clock = new MutableClock(BASE_TIME);
        backingRepo = new InMemoryConsentRepository();
        backingAisp = new InMemoryAispDataAdapter();
        backingAudit = new InMemoryConsentScopeAuditAdapter();
        consentService = new ConsentManagementService(backingRepo, clock, Duration.ofMinutes(30));
    }

    @Test
    void validatesConsentRecoveryPolicyAndTransientFailureDomainGuards() {
        ConsentRecoveryPolicy defaults = ConsentRecoveryPolicy.defaults();
        assertEquals(3, defaults.maxAttempts());
        assertEquals(3, defaults.circuitFailureThreshold());
        assertEquals(Duration.ofSeconds(30), defaults.circuitOpenDuration());
        assertEquals(1, defaults.halfOpenMaxProbes());

        assertThrows(IllegalArgumentException.class, () ->
                new ConsentRecoveryPolicy(0, 3, Duration.ofSeconds(30), 1));
        assertThrows(IllegalArgumentException.class, () ->
                new ConsentRecoveryPolicy(6, 3, Duration.ofSeconds(30), 1));
        assertThrows(IllegalArgumentException.class, () ->
                new ConsentRecoveryPolicy(3, 0, Duration.ofSeconds(30), 1));
        assertThrows(IllegalArgumentException.class, () ->
                new ConsentRecoveryPolicy(3, 21, Duration.ofSeconds(30), 1));
        assertThrows(IllegalArgumentException.class, () ->
                new ConsentRecoveryPolicy(3, 3, null, 1));
        assertThrows(IllegalArgumentException.class, () ->
                new ConsentRecoveryPolicy(3, 3, Duration.ZERO, 1));
        assertThrows(IllegalArgumentException.class, () ->
                new ConsentRecoveryPolicy(3, 3, Duration.ofSeconds(301), 1));
        assertThrows(IllegalArgumentException.class, () ->
                new ConsentRecoveryPolicy(3, 3, Duration.ofSeconds(30), 0));
        assertThrows(IllegalArgumentException.class, () ->
                new ConsentRecoveryPolicy(3, 3, Duration.ofSeconds(30), 6));

        TransientDownstreamFailureException withCause = new TransientDownstreamFailureException(
                "CONSENT_REPOSITORY", "timeout", new RuntimeException("socket reset"));
        assertEquals("CONSENT_REPOSITORY", withCause.dependencyName());
        assertNotNull(withCause.getCause());
        assertThrows(IllegalArgumentException.class, () ->
                new TransientDownstreamFailureException(" ", "blank dep"));
        assertThrows(IllegalArgumentException.class, () ->
                new TransientDownstreamFailureException(null, "null dep"));

        // DownstreamRecoveryStatus and ConsentScopeRecoveryUnavailableException validation guards
        assertThrows(IllegalArgumentException.class, () ->
                new DownstreamRecoveryStatus(" ", RecoveryCircuitState.CLOSED, 0, 0, 0, null, null));
        assertThrows(IllegalArgumentException.class, () ->
                new DownstreamRecoveryStatus(null, RecoveryCircuitState.CLOSED, 0, 0, 0, null, null));
        assertThrows(IllegalArgumentException.class, () ->
                new DownstreamRecoveryStatus("CONSENT_REPOSITORY", RecoveryCircuitState.CLOSED, -1, 0, 0, null, null));
        assertThrows(IllegalArgumentException.class, () ->
                new DownstreamRecoveryStatus("CONSENT_REPOSITORY", RecoveryCircuitState.CLOSED, 0, -1, 0, null, null));
        assertThrows(IllegalArgumentException.class, () ->
                new DownstreamRecoveryStatus("CONSENT_REPOSITORY", RecoveryCircuitState.CLOSED, 0, 0, -1, null, null));
        assertThrows(IllegalArgumentException.class, () ->
                new ConsentScopeRecoveryUnavailableException(
                        "DOWNSTREAM_RECOVERY_EXHAUSTED", "msg", "", "", " ", 1, RecoveryCircuitState.OPEN, 30L));
        assertThrows(IllegalArgumentException.class, () ->
                new ConsentScopeRecoveryUnavailableException(
                        "DOWNSTREAM_RECOVERY_EXHAUSTED", "msg", "", "", null, 1, RecoveryCircuitState.OPEN, 30L));
    }

    @Test
    void recoversFromTransientRepositoryAispAndAuditFailuresWithSingleUnbrokenAuditRecord() {
        Consent created = consentService.createConsent("accounts balances", Duration.ofHours(1));
        Consent authorised = consentService.authorizeConsent(created.consentId());
        ConsentTokenContext token = validToken(authorised.consentId());

        AtomicInteger repoFails = new AtomicInteger(2);
        AtomicInteger aispFails = new AtomicInteger(1);
        AtomicInteger auditFails = new AtomicInteger(1);
        AtomicInteger repoCalls = new AtomicInteger();
        AtomicInteger aispCalls = new AtomicInteger();
        AtomicInteger auditCalls = new AtomicInteger();

        ConsentScopeEnforcementService service = new ConsentScopeEnforcementService(
                flakyRepo(repoFails, new AtomicBoolean(false), new AtomicInteger(0), repoCalls),
                flakyAisp(aispFails, new AtomicBoolean(false), aispCalls),
                flakyAudit(auditFails, new AtomicBoolean(false), auditCalls),
                clock,
                new ConsentRecoveryPolicy(3, 3, Duration.ofSeconds(30), 1)
        );

        EnforceConsentScopeUseCase.EnforcedBalanceResult res = service.enforceAndReadBalances(
                authorised.consentId(), "OPF-ACC-001", token, "ix-145-rec-01", authorised.version());

        assertEquals(ConsentScopeEnforcementDecision.Outcome.GRANTED, res.decision().outcome());
        assertFalse(res.balances().isEmpty());
        assertEquals(3, repoCalls.get());
        assertEquals(2, aispCalls.get());
        assertEquals(2, auditCalls.get());
        assertEquals(1, service.getAuditTrail(authorised.consentId()).size());
        assertTrue(service.verifyAuditIntegrity());

        assertEquals(1L, service.getRecoveryStatus("CONSENT_REPOSITORY").totalRecoveredCalls());
        assertEquals(1L, service.getRecoveryStatus("AISP_DATA_PORT").totalRecoveredCalls());
        assertEquals(1L, service.getRecoveryStatus("CONSENT_AUDIT_PORT").totalRecoveredCalls());
        assertEquals(3, service.getAllRecoveryStatuses().size());
        for (DownstreamRecoveryStatus st : service.getAllRecoveryStatuses()) {
            assertEquals(RecoveryCircuitState.CLOSED, st.circuitState());
            assertEquals(0, st.consecutiveFailures());
            assertNull(st.circuitOpenedAt());
            assertNull(st.nextProbeAt());
        }
    }

    @Test
    void opensCircuitOnPersistentRepositoryOutageFastFailsAndRecoversAfterHalfOpenProbe() {
        Consent created = consentService.createConsent("accounts balances", Duration.ofHours(1));
        Consent authorised = consentService.authorizeConsent(created.consentId());
        ConsentTokenContext token = validToken(authorised.consentId());

        AtomicBoolean repoDown = new AtomicBoolean(true);
        AtomicInteger repoCalls = new AtomicInteger();

        ConsentScopeEnforcementService service = new ConsentScopeEnforcementService(
                flakyRepo(new AtomicInteger(0), repoDown, new AtomicInteger(0), repoCalls),
                backingAisp,
                backingAudit,
                clock,
                new ConsentRecoveryPolicy(2, 2, Duration.ofSeconds(30), 1)
        );

        // Attempt 1: retries 2 times, fails closed with DOWNSTREAM_RECOVERY_EXHAUSTED, circuit still CLOSED (1/2)
        ConsentScopeRecoveryUnavailableException ex1 = assertThrows(
                ConsentScopeRecoveryUnavailableException.class,
                () -> service.enforceScope(authorised.consentId(), "balances", token, "ix-145-o1", 1L)
        );
        assertEquals("DOWNSTREAM_RECOVERY_EXHAUSTED", ex1.reasonCode());
        assertEquals("CONSENT_REPOSITORY", ex1.dependencyName());
        assertEquals(2, ex1.attemptsExecuted());
        assertEquals(RecoveryCircuitState.CLOSED, ex1.circuitState());
        assertEquals(64, ex1.entryHash().length());
        assertEquals(2, repoCalls.get());

        // Attempt 2: retries 2 times, reaches threshold -> circuit opens
        ConsentScopeRecoveryUnavailableException ex2 = assertThrows(
                ConsentScopeRecoveryUnavailableException.class,
                () -> service.enforceScope(authorised.consentId(), "balances", token, "ix-145-o2", 1L)
        );
        assertEquals("DOWNSTREAM_RECOVERY_EXHAUSTED", ex2.reasonCode());
        assertEquals(RecoveryCircuitState.OPEN, ex2.circuitState());
        assertEquals(30L, ex2.retryAfterSeconds());
        assertEquals(4, repoCalls.get());

        DownstreamRecoveryStatus openStatus = service.getRecoveryStatus("CONSENT_REPOSITORY");
        assertEquals(RecoveryCircuitState.OPEN, openStatus.circuitState());
        assertEquals(2, openStatus.consecutiveFailures());
        assertEquals(2L, openStatus.totalFailedClosedCalls());
        assertEquals(BASE_TIME, openStatus.circuitOpenedAt());
        assertEquals(BASE_TIME.plusSeconds(30), openStatus.nextProbeAt());

        // Attempt 3 while OPEN (10s elapsed): fast-fails with 0 downstream calls and retryAfter = 20s
        clock.advanceSeconds(10);
        ConsentScopeRecoveryUnavailableException fastFail = assertThrows(
                ConsentScopeRecoveryUnavailableException.class,
                () -> service.enforceScope(authorised.consentId(), "balances", token, "ix-145-o3", 1L)
        );
        assertEquals("CIRCUIT_BREAKER_OPEN", fastFail.reasonCode());
        assertEquals(0, fastFail.attemptsExecuted());
        assertEquals(RecoveryCircuitState.OPEN, fastFail.circuitState());
        assertEquals(20L, fastFail.retryAfterSeconds());
        assertEquals(4, repoCalls.get());

        // Advance past cooldown (total 31s), repo STILL down -> HALF_OPEN probe fails in 1 attempt and re-opens circuit
        clock.advanceSeconds(21);
        ConsentScopeRecoveryUnavailableException failedProbe = assertThrows(
                ConsentScopeRecoveryUnavailableException.class,
                () -> service.enforceScope(authorised.consentId(), "balances", token, "ix-145-o4", 1L)
        );
        assertEquals("DOWNSTREAM_RECOVERY_EXHAUSTED", failedProbe.reasonCode());
        assertEquals(1, failedProbe.attemptsExecuted());
        assertEquals(RecoveryCircuitState.OPEN, failedProbe.circuitState());
        assertEquals(5, repoCalls.get());

        // Advance another 30s, repo recovers -> HALF_OPEN probe succeeds and closes circuit
        clock.advanceSeconds(30);
        repoDown.set(false);
        EnforceConsentScopeUseCase.EnforcedScopeResult recovered = service.enforceScope(
                authorised.consentId(), "balances", token, "ix-145-o5", 1L);
        assertEquals(ConsentScopeEnforcementDecision.Outcome.GRANTED, recovered.decision().outcome());
        assertEquals(RecoveryCircuitState.CLOSED,
                service.getRecoveryStatus("CONSENT_REPOSITORY").circuitState());
        assertEquals(0, service.getRecoveryStatus("CONSENT_REPOSITORY").consecutiveFailures());
        assertEquals(1L, service.getRecoveryStatus("CONSENT_REPOSITORY").totalRecoveredCalls());
        assertTrue(service.verifyAuditIntegrity());
        assertEquals(5, service.getAuditTrail(authorised.consentId()).size());
    }

    @Test
    void enforcesHalfOpenSingleProbeSaturationAndPreventsRecoveryDogpile() throws Exception {
        Consent created = consentService.createConsent("accounts balances", Duration.ofHours(1));
        Consent authorised = consentService.authorizeConsent(created.consentId());
        ConsentTokenContext token = validToken(authorised.consentId());

        AtomicBoolean repoDown = new AtomicBoolean(true);
        AtomicBoolean holdProbe = new AtomicBoolean(false);
        CountDownLatch probeEntered = new CountDownLatch(1);
        CountDownLatch releaseProbe = new CountDownLatch(1);

        ConsentRepositoryPort gatedRepo = new ConsentRepositoryPort() {
            @Override
            public Consent save(Consent consent) {
                return backingRepo.save(consent);
            }

            @Override
            public Optional<Consent> findById(String consentId) {
                if (repoDown.get()) {
                    throw new TransientDownstreamFailureException("CONSENT_REPOSITORY", "down");
                }
                if (holdProbe.compareAndSet(true, false)) {
                    probeEntered.countDown();
                    try {
                        releaseProbe.await();
                    } catch (InterruptedException ex) {
                        Thread.currentThread().interrupt();
                    }
                }
                return backingRepo.findById(consentId);
            }

            @Override
            public boolean compareAndSet(Consent updated, long expectedVersion) {
                return backingRepo.compareAndSet(updated, expectedVersion);
            }
        };

        // Create second consent so concurrent caller does not serialize on same consent stripe lock
        Consent created2 = consentService.createConsent("accounts balances", Duration.ofHours(1));
        Consent authorised2 = consentService.authorizeConsent(created2.consentId());
        ConsentTokenContext token2 = validToken(authorised2.consentId());

        ConsentScopeEnforcementService service = new ConsentScopeEnforcementService(
                gatedRepo,
                backingAisp,
                backingAudit,
                clock,
                new ConsentRecoveryPolicy(1, 1, Duration.ofSeconds(10), 1)
        );

        // Trip circuit to OPEN
        assertThrows(ConsentScopeRecoveryUnavailableException.class, () ->
                service.enforceScope(authorised.consentId(), "balances", token, "ix-dog-1", 1L));
        assertEquals(RecoveryCircuitState.OPEN,
                service.getRecoveryStatus("CONSENT_REPOSITORY").circuitState());

        // Advance past cooldown and start probe 1 (held inside repo)
        clock.advanceSeconds(11);
        repoDown.set(false);
        holdProbe.set(true);

        try (ExecutorService pool = Executors.newFixedThreadPool(2)) {
            Future<EnforceConsentScopeUseCase.EnforcedScopeResult> probeFuture = pool.submit(() ->
                    service.enforceScope(authorised.consentId(), "balances", token, "ix-dog-p1", 1L));
            probeEntered.await();

            // While probe 1 occupies the single HALF_OPEN permit, probe 2 must fast-fail (anti-dogpile)
            ConsentScopeRecoveryUnavailableException saturated = assertThrows(
                    ConsentScopeRecoveryUnavailableException.class,
                    () -> service.enforceScope(authorised2.consentId(), "balances", token2, "ix-dog-p2", 1L)
            );
            assertEquals("CIRCUIT_BREAKER_OPEN", saturated.reasonCode());
            assertEquals(RecoveryCircuitState.HALF_OPEN, saturated.circuitState());
            assertEquals(0, saturated.attemptsExecuted());

            releaseProbe.countDown();
            assertEquals(ConsentScopeEnforcementDecision.Outcome.GRANTED, probeFuture.get().decision().outcome());
        }
        assertEquals(RecoveryCircuitState.CLOSED,
                service.getRecoveryStatus("CONSENT_REPOSITORY").circuitState());
    }

    @Test
    void handlesPersistentAispFailurePersistentAuditFailureAndTransientCasExpiryAndRevokeRecovery() {
        Consent created = consentService.createConsent("accounts balances", Duration.ofHours(1));
        Consent authorised = consentService.authorizeConsent(created.consentId());
        ConsentTokenContext token = validToken(authorised.consentId());

        // 1. Persistent AISP failure fails closed with audited DENIED entry
        AtomicBoolean aispDown = new AtomicBoolean(true);
        ConsentScopeEnforcementService aispFailService = new ConsentScopeEnforcementService(
                backingRepo,
                flakyAisp(new AtomicInteger(0), aispDown, new AtomicInteger()),
                backingAudit,
                clock,
                new ConsentRecoveryPolicy(2, 1, Duration.ofSeconds(15), 1)
        );
        ConsentScopeRecoveryUnavailableException aispEx = assertThrows(
                ConsentScopeRecoveryUnavailableException.class,
                () -> aispFailService.enforceAndReadBalances(
                        authorised.consentId(), "OPF-ACC-001", token, "ix-aisp-down", 1L)
        );
        assertEquals("DOWNSTREAM_RECOVERY_EXHAUSTED", aispEx.reasonCode());
        assertEquals("AISP_DATA_PORT", aispEx.dependencyName());
        assertEquals(RecoveryCircuitState.OPEN, aispEx.circuitState());
        assertEquals(64, aispEx.entryHash().length());
        assertTrue(aispFailService.verifyAuditIntegrity());

        // 2. Persistent audit outage fails closed with AUDIT_PERSISTENCE_UNAVAILABLE and zero unaudited grants
        InMemoryConsentScopeAuditAdapter isolatedAudit = new InMemoryConsentScopeAuditAdapter();
        ConsentScopeEnforcementService auditFailService = new ConsentScopeEnforcementService(
                backingRepo,
                backingAisp,
                new ConsentScopeAuditPort() {
                    @Override
                    public ConsentScopeAuditEntry append(
                            String auditId, String consentId, String clientId, String interactionId,
                            ConsentScopeEnforcementDecision.Outcome outcome, String reasonCode,
                            String requestedScope, String grantedScope, Instant recordedAt
                    ) {
                        throw new TransientDownstreamFailureException("CONSENT_AUDIT_PORT", "audit store down");
                    }

                    @Override
                    public List<ConsentScopeAuditEntry> findByConsentId(String consentId) {
                        return isolatedAudit.findByConsentId(consentId);
                    }

                    @Override
                    public List<ConsentScopeAuditEntry> findAll() {
                        return isolatedAudit.findAll();
                    }

                    @Override
                    public boolean verifyChainIntegrity() {
                        return isolatedAudit.verifyChainIntegrity();
                    }
                },
                clock,
                new ConsentRecoveryPolicy(2, 2, Duration.ofSeconds(15), 1)
        );
        ConsentScopeRecoveryUnavailableException audEx = assertThrows(
                ConsentScopeRecoveryUnavailableException.class,
                () -> auditFailService.enforceScope(authorised.consentId(), "balances", token, "ix-aud-down", 1L)
        );
        assertEquals("AUDIT_PERSISTENCE_UNAVAILABLE", audEx.reasonCode());
        assertEquals("CONSENT_AUDIT_PORT", audEx.dependencyName());
        assertEquals("", audEx.auditId());
        assertEquals("", audEx.entryHash());
        assertTrue(isolatedAudit.findAll().isEmpty());

        // 3. Transient CAS failure during revokeConsent recovers atomically without state corruption
        AtomicInteger casFails = new AtomicInteger(1);
        ConsentScopeEnforcementService revokeRecoveryService = new ConsentScopeEnforcementService(
                flakyRepo(new AtomicInteger(1), new AtomicBoolean(false), casFails, new AtomicInteger()),
                backingAisp,
                backingAudit,
                clock,
                new ConsentRecoveryPolicy(3, 3, Duration.ofSeconds(30), 1)
        );
        EnforceConsentScopeUseCase.RevocationResult rev = revokeRecoveryService.revokeConsent(
                authorised.consentId(), 1L, token, "ix-rev-rec");
        assertEquals(ConsentStatus.REVOKED, rev.status());
        assertEquals(2L, rev.consentVersion());
        assertTrue(revokeRecoveryService.verifyAuditIntegrity());

        // 4. Policy denials and 404s never retry and never trip circuit breakers
        Consent narrow = consentService.createConsent("accounts", Duration.ofHours(1));
        Consent narrowAuth = consentService.authorizeConsent(narrow.consentId());
        ConsentTokenContext narrowTok = validToken(narrowAuth.consentId());
        AtomicInteger narrowRepoCalls = new AtomicInteger();
        ConsentScopeEnforcementService healthyService = new ConsentScopeEnforcementService(
                flakyRepo(new AtomicInteger(0), new AtomicBoolean(false), new AtomicInteger(0), narrowRepoCalls),
                backingAisp,
                backingAudit,
                clock,
                new ConsentRecoveryPolicy(3, 1, Duration.ofSeconds(15), 1)
        );
        assertEquals("CONSENT_SCOPE_INSUFFICIENT", assertThrows(ConsentScopeEnforcementException.class, () ->
                healthyService.enforceScope(narrowAuth.consentId(), "balances", narrowTok, "ix-deny-nr", 1L)).reasonCode());
        assertEquals(1, narrowRepoCalls.get());
        assertEquals(RecoveryCircuitState.CLOSED,
                healthyService.getRecoveryStatus("CONSENT_REPOSITORY").circuitState());

        Consent full = consentService.createConsent("accounts balances", Duration.ofHours(1));
        Consent fullAuth = consentService.authorizeConsent(full.consentId());
        assertThrows(AispAccountNotFoundException.class, () ->
                healthyService.enforceAndReadBalances(
                        fullAuth.consentId(), "OPF-ACC-404", validToken(fullAuth.consentId()), "ix-404-nr", 1L));
        assertEquals(RecoveryCircuitState.CLOSED,
                healthyService.getRecoveryStatus("AISP_DATA_PORT").circuitState());

        // 5. Unknown dependency query fails closed with IllegalArgumentException
        assertThrows(IllegalArgumentException.class, () -> healthyService.getRecoveryStatus("UNKNOWN_DEP"));
        assertThrows(IllegalArgumentException.class, () -> healthyService.getRecoveryStatus(null));

        // 6. Audit port circuit opens after threshold failures and fast-fails with 0 attempts; non-transient audit error rethrows
        AtomicBoolean auditTransient = new AtomicBoolean(true);
        AtomicBoolean auditNonTransient = new AtomicBoolean(false);
        AtomicInteger auditCalls = new AtomicInteger();
        ConsentScopeEnforcementService auditCircuitService = new ConsentScopeEnforcementService(
                backingRepo,
                backingAisp,
                new ConsentScopeAuditPort() {
                    @Override
                    public ConsentScopeAuditEntry append(
                            String auditId, String consentId, String clientId, String interactionId,
                            ConsentScopeEnforcementDecision.Outcome outcome, String reasonCode,
                            String requestedScope, String grantedScope, Instant recordedAt
                    ) {
                        auditCalls.incrementAndGet();
                        if (auditNonTransient.get()) {
                            throw new IllegalStateException("fatal serialization error");
                        }
                        if (auditTransient.get()) {
                            throw new TransientDownstreamFailureException("CONSENT_AUDIT_PORT", "audit outage");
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
                },
                clock,
                new ConsentRecoveryPolicy(1, 1, Duration.ofSeconds(15), 1)
        );
        ConsentScopeRecoveryUnavailableException tripAudit = assertThrows(
                ConsentScopeRecoveryUnavailableException.class,
                () -> auditCircuitService.enforceScope(fullAuth.consentId(), "balances", validToken(fullAuth.consentId()), "ix-aud-trip", 1L)
        );
        assertEquals("AUDIT_PERSISTENCE_UNAVAILABLE", tripAudit.reasonCode());
        assertEquals(RecoveryCircuitState.OPEN, tripAudit.circuitState());
        assertEquals(1, auditCalls.get());

        // Second call while audit circuit is OPEN fast-fails with 0 attempts
        ConsentScopeRecoveryUnavailableException openAudit = assertThrows(
                ConsentScopeRecoveryUnavailableException.class,
                () -> auditCircuitService.enforceScope(fullAuth.consentId(), "balances", validToken(fullAuth.consentId()), "ix-aud-open", 1L)
        );
        assertEquals("AUDIT_PERSISTENCE_UNAVAILABLE", openAudit.reasonCode());
        assertEquals(0, openAudit.attemptsExecuted());
        assertEquals(1, auditCalls.get());

        // Advance past cooldown; non-transient error during HALF_OPEN rethrows immediately and resets HALF_OPEN
        clock.advanceSeconds(16);
        auditTransient.set(false);
        auditNonTransient.set(true);
        assertThrows(IllegalStateException.class, () ->
                auditCircuitService.enforceScope(fullAuth.consentId(), "balances", validToken(fullAuth.consentId()), "ix-aud-nt", 1L));
        assertEquals(RecoveryCircuitState.CLOSED,
                auditCircuitService.getRecoveryStatus("CONSENT_AUDIT_PORT").circuitState());

        // 7. Non-transient exception from repository during HALF_OPEN rethrows and closes circuit
        AtomicBoolean repoTransientFlag = new AtomicBoolean(true);
        AtomicBoolean repoNonTransientFlag = new AtomicBoolean(false);
        ConsentScopeEnforcementService repoNonTransientService = new ConsentScopeEnforcementService(
                new ConsentRepositoryPort() {
                    @Override
                    public Consent save(Consent consent) {
                        return backingRepo.save(consent);
                    }

                    @Override
                    public Optional<Consent> findById(String consentId) {
                        if (repoNonTransientFlag.get()) {
                            throw new IllegalStateException("corrupt query syntax");
                        }
                        if (repoTransientFlag.get()) {
                            throw new TransientDownstreamFailureException("CONSENT_REPOSITORY", "timeout");
                        }
                        return backingRepo.findById(consentId);
                    }
                },
                backingAisp,
                backingAudit,
                clock,
                new ConsentRecoveryPolicy(1, 1, Duration.ofSeconds(10), 2)
        );
        assertThrows(ConsentScopeRecoveryUnavailableException.class, () ->
                repoNonTransientService.enforceScope(fullAuth.consentId(), "balances", validToken(fullAuth.consentId()), "ix-rnt-1", 1L));
        clock.advanceSeconds(11);
        repoTransientFlag.set(false);
        repoNonTransientFlag.set(true);
        assertThrows(IllegalStateException.class, () ->
                repoNonTransientService.enforceScope(fullAuth.consentId(), "balances", validToken(fullAuth.consentId()), "ix-rnt-2", 1L));
        assertEquals(RecoveryCircuitState.CLOSED,
                repoNonTransientService.getRecoveryStatus("CONSENT_REPOSITORY").circuitState());
    }

    @Test
    void enforcesBoundedRecoveryIoBudgetAndZeroFilesystemScansOnRequestPaths() throws IOException {
        Consent created = consentService.createConsent("accounts balances", Duration.ofHours(1));
        Consent authorised = consentService.authorizeConsent(created.consentId());
        ConsentTokenContext token = validToken(authorised.consentId());

        AtomicInteger repoFails = new AtomicInteger(0);
        AtomicInteger aispFails = new AtomicInteger(0);
        AtomicInteger repoCalls = new AtomicInteger(0);
        AtomicInteger aispCalls = new AtomicInteger(0);

        ConsentScopeEnforcementService service = new ConsentScopeEnforcementService(
                flakyRepo(repoFails, new AtomicBoolean(false), new AtomicInteger(0), repoCalls),
                flakyAisp(aispFails, new AtomicBoolean(false), aispCalls),
                backingAudit,
                clock,
                ConsentRecoveryPolicy.defaults()
        );

        long startNanos = System.nanoTime();
        for (int i = 0; i < 30; i++) {
            int rb = repoCalls.get();
            int ab = aispCalls.get();
            if (i % 2 == 0) {
                repoFails.set(1);
            }
            if (i % 3 == 0) {
                aispFails.set(1);
            }
            EnforceConsentScopeUseCase.EnforcedBalanceResult res = service.enforceAndReadBalances(
                    authorised.consentId(), "OPF-ACC-001", token, "ix-io-" + i, 1L);
            assertEquals(ConsentScopeEnforcementDecision.Outcome.GRANTED, res.decision().outcome());
            assertTrue(repoCalls.get() - rb <= 3);
            assertTrue(aispCalls.get() - ab <= 3);
        }
        long elapsedMs = (System.nanoTime() - startNanos) / 1_000_000L;
        assertTrue(elapsedMs < 500L, "Expected 30 recovery-enforced requests under 500ms, got " + elapsedMs + "ms");

        Path serviceSrc = Path.of("src/main/java/com/xbank/opf/party/application/service/ConsentScopeEnforcementService.java");
        Path controllerSrc = Path.of("src/main/java/com/xbank/opf/party/infrastructure/adapter/in/web/ConsentScopeEnforcementController.java");
        for (Path p : List.of(serviceSrc, controllerSrc)) {
            String content = Files.readString(p, StandardCharsets.UTF_8);
            assertFalse(content.contains("Files.walk"));
            assertFalse(content.contains("Files.list"));
            assertFalse(content.contains("java.io.File"));
        }
    }

    private ConsentTokenContext validToken(String consentId) {
        return ConsentTokenContext.authenticated(
                "tpp-145",
                Set.of("openfinance:accounts.read", "accounts", "balances"),
                consentId,
                clock.instant().plusSeconds(600),
                true
        );
    }

    private ConsentRepositoryPort flakyRepo(
            AtomicInteger transientFails,
            AtomicBoolean alwaysDown,
            AtomicInteger casTransientFails,
            AtomicInteger callCounter
    ) {
        return new ConsentRepositoryPort() {
            @Override
            public Consent save(Consent consent) {
                return backingRepo.save(consent);
            }

            @Override
            public Optional<Consent> findById(String consentId) {
                callCounter.incrementAndGet();
                if (alwaysDown.get() || transientFails.getAndUpdate(v -> v > 0 ? v - 1 : 0) > 0) {
                    throw new TransientDownstreamFailureException("CONSENT_REPOSITORY", "transient repo error");
                }
                return backingRepo.findById(consentId);
            }

            @Override
            public boolean compareAndSet(Consent updated, long expectedVersion) {
                if (alwaysDown.get() || casTransientFails.getAndUpdate(v -> v > 0 ? v - 1 : 0) > 0) {
                    throw new TransientDownstreamFailureException("CONSENT_REPOSITORY", "transient cas error");
                }
                return backingRepo.compareAndSet(updated, expectedVersion);
            }
        };
    }

    private AispDataPort flakyAisp(
            AtomicInteger transientFails,
            AtomicBoolean alwaysDown,
            AtomicInteger callCounter
    ) {
        return new AispDataPort() {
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
                callCounter.incrementAndGet();
                if (alwaysDown.get() || transientFails.getAndUpdate(v -> v > 0 ? v - 1 : 0) > 0) {
                    throw new TransientDownstreamFailureException("AISP_DATA_PORT", "transient aisp error");
                }
                return backingAisp.findBalances(accountId, limit);
            }

            @Override
            public List<AispTransaction> findTransactions(String accountId, int limit) {
                return backingAisp.findTransactions(accountId, limit);
            }
        };
    }

    private ConsentScopeAuditPort flakyAudit(
            AtomicInteger transientFails,
            AtomicBoolean alwaysDown,
            AtomicInteger callCounter
    ) {
        return new ConsentScopeAuditPort() {
            @Override
            public ConsentScopeAuditEntry append(
                    String auditId, String consentId, String clientId, String interactionId,
                    ConsentScopeEnforcementDecision.Outcome outcome, String reasonCode,
                    String requestedScope, String grantedScope, Instant recordedAt
            ) {
                callCounter.incrementAndGet();
                if (alwaysDown.get() || transientFails.getAndUpdate(v -> v > 0 ? v - 1 : 0) > 0) {
                    throw new TransientDownstreamFailureException("CONSENT_AUDIT_PORT", "transient audit error");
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
    }

    private static final class MutableClock extends Clock {
        private final AtomicReference<Instant> now;

        private MutableClock(Instant initial) {
            this.now = new AtomicReference<>(initial);
        }

        void advanceSeconds(long seconds) {
            now.updateAndGet(t -> t.plusSeconds(seconds));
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
            return now.get();
        }
    }
}
