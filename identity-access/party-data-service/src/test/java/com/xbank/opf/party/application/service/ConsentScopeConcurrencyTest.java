package com.xbank.opf.party.application.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.xbank.opf.party.application.port.in.EnforceConsentScopeUseCase;
import com.xbank.opf.party.domain.model.Consent;
import com.xbank.opf.party.domain.model.ConsentScope;
import com.xbank.opf.party.domain.model.ConsentScopeAuditEntry;
import com.xbank.opf.party.domain.model.ConsentScopeConcurrencyConflictException;
import com.xbank.opf.party.domain.model.ConsentScopeEnforcementDecision;
import com.xbank.opf.party.domain.model.ConsentScopeEnforcementException;
import com.xbank.opf.party.domain.model.ConsentStatus;
import com.xbank.opf.party.domain.model.ConsentTokenContext;
import com.xbank.opf.party.domain.port.out.ConsentRepositoryPort;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.ConsentDocument;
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
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Concurrency, optimistic CAS versioning, linearizable revocation, and I/O budget tests for OPF-139.
 */
class ConsentScopeConcurrencyTest {

    private static final Instant BASE_TIME = Instant.parse("2026-12-30T14:00:00Z");

    private InMemoryConsentRepository consentRepository;
    private ConsentManagementService consentService;
    private InMemoryConsentScopeAuditAdapter auditAdapter;
    private ConsentScopeEnforcementService service;

    @BeforeEach
    void setUp() {
        Clock fixedClock = Clock.fixed(BASE_TIME, ZoneOffset.UTC);
        consentRepository = new InMemoryConsentRepository();
        consentService = new ConsentManagementService(consentRepository, fixedClock, Duration.ofMinutes(30));
        auditAdapter = new InMemoryConsentScopeAuditAdapter();
        service = new ConsentScopeEnforcementService(
                consentRepository,
                new InMemoryAispDataAdapter(),
                auditAdapter,
                fixedClock
        );
    }

    @Test
    void incrementsConsentVersionMonotonicallyAndEnforcesAtomicCompareAndSet() {
        Consent created = consentService.createConsent("accounts balances", Duration.ofHours(1));
        assertEquals(0L, created.version());

        Consent authorised = consentService.authorizeConsent(created.consentId());
        assertEquals(1L, authorised.version());
        // Authorizing an already authorised consent is idempotent and keeps version
        assertEquals(authorised, authorised.authorize(BASE_TIME.plusSeconds(5)));

        // Atomic CAS succeeds on matching expectedVersion
        Consent revoked = authorised.revoke(BASE_TIME.plusSeconds(10));
        assertEquals(2L, revoked.version());
        assertEquals(revoked, revoked.revoke(BASE_TIME.plusSeconds(12)));
        assertTrue(consentRepository.compareAndSet(revoked, 1L));

        // Stale CAS write fails without corrupting the committed state
        Consent staleWrite = authorised.expireIfNeeded(BASE_TIME.plus(Duration.ofHours(2)));
        assertFalse(consentRepository.compareAndSet(staleWrite, 1L));
        Consent persisted = consentRepository.findById(created.consentId()).orElseThrow();
        assertEquals(ConsentStatus.REVOKED, persisted.status());
        assertEquals(2L, persisted.version());

        // Missing consent CAS returns false; null consent fails closed with IllegalArgumentException
        Consent unknown = Consent.create("c-unknown", ConsentScope.parseRequired("accounts"), BASE_TIME, Duration.ofMinutes(5));
        assertFalse(consentRepository.compareAndSet(unknown, 0L));
        assertThrows(IllegalArgumentException.class, () -> consentRepository.compareAndSet(null, 0L));

        // 7-arg backward-compatible constructor defaults version to 0
        Consent legacy = new Consent(
                "c-legacy",
                ConsentScope.parseRequired("accounts"),
                ConsentStatus.AWAITING_AUTHORISATION,
                BASE_TIME,
                BASE_TIME.plusSeconds(60),
                null,
                null
        );
        assertEquals(0L, legacy.version());

        // Domain boundary guards reject blank ID, non-positive TTL, invalid expiry, and negative version
        assertThrows(IllegalArgumentException.class, () -> new Consent(
                " ", created.scope(), created.status(), created.createdAt(), created.expiresAt(), null, null, 0L));
        assertThrows(IllegalArgumentException.class, () -> new Consent(
                created.consentId(), created.scope(), created.status(), BASE_TIME, BASE_TIME, null, null, 0L));
        assertThrows(IllegalArgumentException.class, () -> Consent.create(
                "c-bad-ttl", created.scope(), BASE_TIME, Duration.ZERO));
        assertThrows(IllegalArgumentException.class, () -> Consent.create(
                "c-neg-ttl", created.scope(), BASE_TIME, Duration.ofSeconds(-5)));
        assertThrows(IllegalArgumentException.class, () -> new Consent(
                created.consentId(),
                created.scope(),
                created.status(),
                created.createdAt(),
                created.expiresAt(),
                created.authorisedAt(),
                created.revokedAt(),
                -1L
        ));
    }

    @Test
    void exercisesDefaultRepositoryPortCompareAndSetAndConsentDocumentVersionRoundTrip() {
        Map<String, Consent> backing = new HashMap<>();
        ConsentRepositoryPort defaultPort = new ConsentRepositoryPort() {
            @Override
            public Consent save(Consent consent) {
                backing.put(consent.consentId(), consent);
                return consent;
            }

            @Override
            public Optional<Consent> findById(String consentId) {
                return Optional.ofNullable(backing.get(consentId));
            }
        };

        Consent c0 = Consent.create("c-def-1", ConsentScope.parseRequired("accounts"), BASE_TIME, Duration.ofHours(1));
        assertThrows(IllegalArgumentException.class, () -> defaultPort.compareAndSet(null, 0L));
        assertFalse(defaultPort.compareAndSet(c0, 0L));
        defaultPort.save(c0);

        Consent c1 = c0.authorize(BASE_TIME.plusSeconds(5));
        assertFalse(defaultPort.compareAndSet(c1, 99L));
        assertTrue(defaultPort.compareAndSet(c1, 0L));
        assertEquals(1L, defaultPort.findById("c-def-1").orElseThrow().version());

        // ConsentDocument constructors and version getter/setter round-trip
        ConsentDocument emptyDoc = new ConsentDocument();
        emptyDoc.setVersion(7L);
        assertEquals(7L, emptyDoc.getVersion());

        ConsentDocument legacyDoc = new ConsentDocument(
                "c-doc-legacy", null, ConsentStatus.AWAITING_AUTHORISATION.name(),
                BASE_TIME, BASE_TIME.plusSeconds(300), null, null
        );
        assertEquals(0L, legacyDoc.getVersion());
        assertTrue(legacyDoc.getScopes().isEmpty());

        ConsentDocument fromDomain = ConsentDocument.fromDomain(c1);
        assertEquals(1L, fromDomain.getVersion());
        assertEquals(1L, fromDomain.toDomain().version());
    }

    @Test
    void rejectsStaleExpectedVersionFailClosedWithAuditedConflictAndZeroStateCorruption() {
        Consent created = consentService.createConsent("accounts balances", Duration.ofHours(1));
        Consent authorised = consentService.authorizeConsent(created.consentId());

        ConsentTokenContext token = ConsentTokenContext.authenticated(
                "tpp-cas-01",
                Set.of("openfinance:accounts.read", "balances"),
                authorised.consentId(),
                BASE_TIME.plusSeconds(600),
                true
        );

        // Matching version succeeds
        EnforceConsentScopeUseCase.EnforcedScopeResult granted = service.enforceScope(
                authorised.consentId(), "balances", token, "ix-139-match", 1L);
        assertEquals(ConsentScopeEnforcementDecision.Outcome.GRANTED, granted.decision().outcome());
        assertEquals(1L, granted.consentVersion());

        // Stale version fails closed with ConsentScopeConcurrencyConflictException
        ConsentScopeConcurrencyConflictException ex = assertThrows(
                ConsentScopeConcurrencyConflictException.class,
                () -> service.enforceScope(authorised.consentId(), "balances", token, "ix-139-stale", 0L)
        );
        assertEquals("CONSENT_VERSION_CONFLICT", ex.reasonCode());
        assertEquals(0L, ex.expectedVersion());
        assertEquals(1L, ex.actualVersion());
        assertNotNull(ex.auditId());
        assertEquals(64, ex.entryHash().length());

        // Consent remains intact and audit trail is unbroken
        Consent stored = consentRepository.findById(authorised.consentId()).orElseThrow();
        assertEquals(ConsentStatus.AUTHORISED, stored.status());
        assertEquals(1L, stored.version());
        assertTrue(service.verifyAuditIntegrity());
        assertEquals(2, service.getAuditTrail(authorised.consentId()).size());
    }

    @Test
    void linearizesConcurrentScopeEnforcementsAgainstAtomicRevocationWithZeroPostRevocationGrants() throws Exception {
        Consent created = consentService.createConsent("accounts balances", Duration.ofHours(1));
        Consent authorised = consentService.authorizeConsent(created.consentId());

        ConsentTokenContext token = ConsentTokenContext.authenticated(
                "tpp-race-01",
                Set.of("openfinance:accounts.read", "balances"),
                authorised.consentId(),
                BASE_TIME.plusSeconds(600),
                true
        );

        int readerCount = 16;
        CountDownLatch startGate = new CountDownLatch(1);
        AtomicInteger grantedCount = new AtomicInteger();
        AtomicInteger revokedDeniedCount = new AtomicInteger();

        try (ExecutorService pool = Executors.newFixedThreadPool(readerCount + 1)) {
            List<Future<?>> futures = new ArrayList<>();
            for (int i = 0; i < readerCount; i++) {
                final int idx = i;
                futures.add(pool.submit(() -> {
                    startGate.await();
                    try {
                        service.enforceScope(authorised.consentId(), "balances", token, "ix-race-read-" + idx);
                        grantedCount.incrementAndGet();
                    } catch (ConsentScopeEnforcementException ex) {
                        assertEquals("CONSENT_REVOKED", ex.reasonCode());
                        revokedDeniedCount.incrementAndGet();
                    }
                    return null;
                }));
            }
            Future<EnforceConsentScopeUseCase.RevocationResult> revokeFuture = pool.submit(() -> {
                startGate.await();
                return service.revokeConsent(authorised.consentId(), 1L, token, "ix-race-revoke");
            });

            startGate.countDown();
            EnforceConsentScopeUseCase.RevocationResult revocationResult = revokeFuture.get();
            for (Future<?> future : futures) {
                future.get();
            }

            assertEquals(ConsentStatus.REVOKED, revocationResult.status());
            assertEquals(2L, revocationResult.consentVersion());
            assertEquals(readerCount, grantedCount.get() + revokedDeniedCount.get());
        }

        // Verify linearizability on the hash-chained audit trail:
        // No GRANTED outcome may ever appear after CONSENT_REVOKED_ATOMIC.
        assertTrue(service.verifyAuditIntegrity());
        List<ConsentScopeAuditEntry> trail = service.getAuditTrail(authorised.consentId());
        assertEquals(readerCount + 1, trail.size());

        boolean seenRevocation = false;
        for (ConsentScopeAuditEntry entry : trail) {
            if ("CONSENT_REVOKED_ATOMIC".equals(entry.reasonCode())) {
                assertFalse(seenRevocation, "Atomic revocation must be recorded once");
                seenRevocation = true;
            } else if (seenRevocation) {
                assertEquals(ConsentScopeEnforcementDecision.Outcome.DENIED, entry.outcome());
                assertEquals("CONSENT_REVOKED", entry.reasonCode());
            } else {
                assertEquals(ConsentScopeEnforcementDecision.Outcome.GRANTED, entry.outcome());
            }
        }
        assertTrue(seenRevocation);

        // Final consent state must be REVOKED at version 2
        Consent finalConsent = consentRepository.findById(authorised.consentId()).orElseThrow();
        assertEquals(ConsentStatus.REVOKED, finalConsent.status());
        assertEquals(2L, finalConsent.version());
    }

    @Test
    void failsClosedWithConcurrencyConflictWhenExpiryOrRevocationCasLosesToConcurrentUpdate() {
        Consent created = consentService.createConsent("accounts balances", Duration.ofMinutes(10));
        Consent authorised = consentService.authorizeConsent(created.consentId());

        // Repository stub simulating an external node revoking the consent concurrently before CAS completes
        ConsentRepositoryPort racingRepo = new ConsentRepositoryPort() {
            private Consent current = authorised;

            @Override
            public Consent save(Consent consent) {
                current = consent;
                return consent;
            }

            @Override
            public Optional<Consent> findById(String consentId) {
                return authorised.consentId().equals(consentId) ? Optional.of(current) : Optional.empty();
            }

            @Override
            public boolean compareAndSet(Consent updated, long expectedVersion) {
                // Simulate concurrent revocation winning the CAS race
                current = authorised.revoke(BASE_TIME.plus(Duration.ofMinutes(5)));
                return false;
            }
        };

        ConsentScopeEnforcementService laterService = new ConsentScopeEnforcementService(
                racingRepo,
                new InMemoryAispDataAdapter(),
                auditAdapter,
                Clock.fixed(BASE_TIME.plus(Duration.ofMinutes(20)), ZoneOffset.UTC)
        );
        ConsentTokenContext token = ConsentTokenContext.authenticated(
                "tpp-exp-race",
                Set.of("accounts", "balances"),
                authorised.consentId(),
                BASE_TIME.plus(Duration.ofHours(1)),
                true
        );

        ConsentScopeConcurrencyConflictException ex = assertThrows(
                ConsentScopeConcurrencyConflictException.class,
                () -> laterService.enforceScope(authorised.consentId(), "balances", token, "ix-exp-cas-loss")
        );
        assertEquals("CONSENT_CONCURRENCY_CONFLICT", ex.reasonCode());
        assertEquals(1L, ex.expectedVersion());
        assertEquals(2L, ex.actualVersion());
        // Consent remained REVOKED — never overwritten by EXPIRED
        assertEquals(ConsentStatus.REVOKED, racingRepo.findById(authorised.consentId()).orElseThrow().status());

        // Also simulate concurrent modification winning the CAS race during revokeConsent
        Consent created2 = consentService.createConsent("accounts balances", Duration.ofHours(1));
        Consent authorised2 = consentService.authorizeConsent(created2.consentId());
        ConsentRepositoryPort revokeRacingRepo = new ConsentRepositoryPort() {
            private Consent current = authorised2;

            @Override
            public Consent save(Consent consent) {
                current = consent;
                return consent;
            }

            @Override
            public Optional<Consent> findById(String consentId) {
                return authorised2.consentId().equals(consentId) ? Optional.of(current) : Optional.empty();
            }

            @Override
            public boolean compareAndSet(Consent updated, long expectedVersion) {
                current = authorised2.expireIfNeeded(BASE_TIME.plus(Duration.ofHours(2)));
                return false;
            }
        };
        ConsentScopeEnforcementService revokeRaceService = new ConsentScopeEnforcementService(
                revokeRacingRepo,
                new InMemoryAispDataAdapter(),
                auditAdapter,
                Clock.fixed(BASE_TIME, ZoneOffset.UTC)
        );
        ConsentTokenContext token2 = ConsentTokenContext.authenticated(
                "tpp-rev-race",
                Set.of("accounts", "balances"),
                authorised2.consentId(),
                BASE_TIME.plus(Duration.ofHours(1)),
                true
        );
        ConsentScopeConcurrencyConflictException revCasEx = assertThrows(
                ConsentScopeConcurrencyConflictException.class,
                () -> revokeRaceService.revokeConsent(authorised2.consentId(), 1L, token2, "ix-rev-cas-loss")
        );
        assertEquals("CONSENT_CONCURRENCY_CONFLICT", revCasEx.reasonCode());
        assertEquals(1L, revCasEx.expectedVersion());
        assertEquals(2L, revCasEx.actualVersion());
        assertTrue(revokeRaceService.verifyAuditIntegrity());
    }

    @Test
    void enforcesFailClosedGuardsOnAtomicRevocationIncludingStaleVersionAndTokenValidation() {
        Consent created = consentService.createConsent("accounts balances", Duration.ofHours(1));
        Consent authorised = consentService.authorizeConsent(created.consentId());

        ConsentTokenContext validToken = ConsentTokenContext.authenticated(
                "tpp-rev-guard",
                Set.of("accounts", "balances"),
                authorised.consentId(),
                BASE_TIME.plusSeconds(600),
                true
        );

        // Unauthenticated
        assertEquals("TOKEN_UNAUTHENTICATED", assertThrows(ConsentScopeEnforcementException.class, () ->
                service.revokeConsent(authorised.consentId(), 1L, null, "ix-rev-unauth")).reasonCode());

        // Unbound
        ConsentTokenContext unbound = ConsentTokenContext.authenticated(
                "tpp-rev-guard", Set.of("accounts"), authorised.consentId(), BASE_TIME.plusSeconds(600), false);
        assertEquals("TOKEN_NOT_CLIENT_BOUND", assertThrows(ConsentScopeEnforcementException.class, () ->
                service.revokeConsent(authorised.consentId(), 1L, unbound, "ix-rev-unbound")).reasonCode());

        // Expired token
        ConsentTokenContext expiredTok = ConsentTokenContext.authenticated(
                "tpp-rev-guard", Set.of("accounts"), authorised.consentId(), BASE_TIME.minusSeconds(1), true);
        assertEquals("TOKEN_EXPIRED", assertThrows(ConsentScopeEnforcementException.class, () ->
                service.revokeConsent(authorised.consentId(), 1L, expiredTok, "ix-rev-exp")).reasonCode());

        // Blank consentId
        assertEquals("INVALID_SCOPE_REQUEST", assertThrows(ConsentScopeEnforcementException.class, () ->
                service.revokeConsent(" ", 1L, validToken, "ix-rev-blank")).reasonCode());

        // Consent mismatch
        ConsentTokenContext wrongConsent = ConsentTokenContext.authenticated(
                "tpp-rev-guard", Set.of("accounts"), "c-other", BASE_TIME.plusSeconds(600), true);
        assertEquals("TOKEN_CONSENT_MISMATCH", assertThrows(ConsentScopeEnforcementException.class, () ->
                service.revokeConsent(authorised.consentId(), 1L, wrongConsent, "ix-rev-mismatch")).reasonCode());

        // Consent not found
        ConsentTokenContext missingTok = ConsentTokenContext.authenticated(
                "tpp-rev-guard", Set.of("accounts"), "c-missing", BASE_TIME.plusSeconds(600), true);
        assertEquals("CONSENT_NOT_FOUND", assertThrows(ConsentScopeEnforcementException.class, () ->
                service.revokeConsent("c-missing", 1L, missingTok, "ix-rev-nf")).reasonCode());

        // Stale expectedVersion -> ConsentScopeConcurrencyConflictException
        ConsentScopeConcurrencyConflictException staleEx = assertThrows(
                ConsentScopeConcurrencyConflictException.class,
                () -> service.revokeConsent(authorised.consentId(), 0L, validToken, "ix-rev-stale")
        );
        assertEquals("CONSENT_VERSION_CONFLICT", staleEx.reasonCode());

        // Valid revocation succeeds and bumps version to 2
        EnforceConsentScopeUseCase.RevocationResult rev = service.revokeConsent(
                authorised.consentId(), 1L, validToken, "ix-rev-ok");
        assertEquals(ConsentStatus.REVOKED, rev.status());
        assertEquals(2L, rev.consentVersion());

        // Second revocation fails closed as CONSENT_REVOKED
        assertEquals("CONSENT_REVOKED", assertThrows(ConsentScopeEnforcementException.class, () ->
                service.revokeConsent(authorised.consentId(), 2L, validToken, "ix-rev-again")).reasonCode());

        assertTrue(service.verifyAuditIntegrity());
    }

    @Test
    void enforcesBoundedIoBudgetAndZeroFilesystemScansOnRequestPaths() throws IOException {
        Consent created = consentService.createConsent("accounts balances", Duration.ofHours(1));
        Consent authorised = consentService.authorizeConsent(created.consentId());
        AtomicInteger readCount = new AtomicInteger();
        ConsentRepositoryPort countingRepo = new ConsentRepositoryPort() {
            @Override
            public Consent save(Consent consent) {
                return consentRepository.save(consent);
            }

            @Override
            public Optional<Consent> findById(String consentId) {
                readCount.incrementAndGet();
                return consentRepository.findById(consentId);
            }

            @Override
            public boolean compareAndSet(Consent updated, long expectedVersion) {
                return consentRepository.compareAndSet(updated, expectedVersion);
            }
        };
        ConsentScopeEnforcementService boundedService = new ConsentScopeEnforcementService(
                countingRepo,
                new InMemoryAispDataAdapter(),
                new InMemoryConsentScopeAuditAdapter(),
                Clock.fixed(BASE_TIME, ZoneOffset.UTC)
        );
        ConsentTokenContext token = ConsentTokenContext.authenticated(
                "tpp-io-01",
                Set.of("accounts", "balances"),
                authorised.consentId(),
                BASE_TIME.plusSeconds(600),
                true
        );

        long startNanos = System.nanoTime();
        for (int i = 0; i < 64; i++) {
            EnforceConsentScopeUseCase.EnforcedBalanceResult res = boundedService.enforceAndReadBalances(
                    authorised.consentId(), "OPF-ACC-001", token, "ix-io-" + i, 1L);
            assertEquals(ConsentScopeEnforcementDecision.Outcome.GRANTED, res.decision().outcome());
            assertTrue(res.balances().size() <= 50);
        }
        long elapsedMs = (System.nanoTime() - startNanos) / 1_000_000L;
        assertEquals(64, readCount.get(), "Must perform exactly 1 repository read per request (zero N+1 loops)");
        assertTrue(elapsedMs <= 500L, "64 balance scope checks exceeded 500 ms budget: " + elapsedMs + " ms");

        for (String rel : List.of(
                "src/main/java/com/xbank/opf/party/application/service/ConsentScopeEnforcementService.java",
                "src/main/java/com/xbank/opf/party/infrastructure/adapter/in/web/ConsentScopeEnforcementController.java"
        )) {
            String src = Files.readString(Path.of(rel), StandardCharsets.UTF_8);
            assertFalse(src.contains("Files.walk"), rel + " must not contain Files.walk");
            assertFalse(src.contains("Files.list"), rel + " must not contain Files.list");
            assertFalse(src.contains("java.io.File"), rel + " must not contain java.io.File");
        }
    }
}
