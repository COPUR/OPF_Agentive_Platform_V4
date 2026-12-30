package com.xbank.opf.party.application.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.xbank.opf.party.application.port.in.EnforceConsentScopeUseCase;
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
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Concurrency, optimistic CAS versioning, and linearizable revocation tests for OPF-139.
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

        // Atomic CAS succeeds on matching expectedVersion
        Consent revoked = authorised.revoke(BASE_TIME.plusSeconds(10));
        assertEquals(2L, revoked.version());
        assertTrue(consentRepository.compareAndSet(revoked, 1L));

        // Stale CAS write fails without corrupting the committed state
        Consent staleWrite = authorised.expireIfNeeded(BASE_TIME.plus(Duration.ofHours(2)));
        assertFalse(consentRepository.compareAndSet(staleWrite, 1L));
        Consent persisted = consentRepository.findById(created.consentId()).orElseThrow();
        assertEquals(ConsentStatus.REVOKED, persisted.status());
        assertEquals(2L, persisted.version());

        // Negative version is rejected at domain boundary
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
    void failsClosedWithConcurrencyConflictWhenExpiryCasLosesToConcurrentRevocation() {
        Consent created = consentService.createConsent("accounts balances", Duration.ofMinutes(10));
        Consent authorised = consentService.authorizeConsent(created.consentId());

        // Repository stub simulating an external node revoking the consent concurrently before CAS expiry completes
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
        assertTrue(laterService.verifyAuditIntegrity());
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
}
