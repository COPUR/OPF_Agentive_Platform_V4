package com.xbank.opf.party.application.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.xbank.opf.party.application.port.in.EnforceConsentScopeUseCase;
import com.xbank.opf.party.domain.model.AispAccount;
import com.xbank.opf.party.domain.model.AispAccountNotFoundException;
import com.xbank.opf.party.domain.model.AispBalance;
import com.xbank.opf.party.domain.model.AispTransaction;
import com.xbank.opf.party.domain.model.Consent;
import com.xbank.opf.party.domain.model.ConsentScopeAuditEntry;
import com.xbank.opf.party.domain.model.ConsentScopeEnforcementDecision;
import com.xbank.opf.party.domain.model.ConsentScopeEnforcementException;
import com.xbank.opf.party.domain.model.ConsentScopeIdempotencyRecord;
import com.xbank.opf.party.domain.model.ConsentTokenContext;
import com.xbank.opf.party.domain.port.out.AispDataPort;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryAispDataAdapter;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryConsentRepository;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryConsentScopeAuditAdapter;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryConsentScopeIdempotencyAdapter;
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

class ConsentScopeEnforcementIdempotencyServiceTest {

    private static final Instant BASE_TIME = Instant.parse("2026-12-30T12:00:00Z");

    private InMemoryConsentRepository consentRepository;
    private ConsentManagementService consentService;
    private InMemoryConsentScopeAuditAdapter auditAdapter;
    private InMemoryConsentScopeIdempotencyAdapter idempotencyAdapter;
    private CountingAispDataPort countingAispDataPort;
    private ConsentScopeEnforcementService service;

    @BeforeEach
    void setUp() {
        Clock fixedClock = Clock.fixed(BASE_TIME, ZoneOffset.UTC);
        consentRepository = new InMemoryConsentRepository();
        consentService = new ConsentManagementService(consentRepository, fixedClock, Duration.ofMinutes(30));
        auditAdapter = new InMemoryConsentScopeAuditAdapter();
        idempotencyAdapter = new InMemoryConsentScopeIdempotencyAdapter();
        countingAispDataPort = new CountingAispDataPort(new InMemoryAispDataAdapter());
        service = new ConsentScopeEnforcementService(
                consentRepository,
                countingAispDataPort,
                auditAdapter,
                idempotencyAdapter,
                fixedClock
        );
    }

    @Test
    void replaysIdenticalScopeAndBalanceEnforcementsWithoutDuplicateSideEffects() {
        Consent consent = consentService.createConsent("accounts balances", Duration.ofHours(1));
        consentService.authorizeConsent(consent.consentId());

        ConsentTokenContext token = ConsentTokenContext.authenticated(
                "tpp-aisp-130",
                Set.of("openfinance:accounts.read", "accounts", "balances"),
                consent.consentId(),
                BASE_TIME.plusSeconds(600),
                true
        );

        EnforceConsentScopeUseCase.IdempotentScopeResult firstScope = service.enforceScopeIdempotent(
                consent.consentId(), "balances", token, "ix-130-1", "idem-scope-001");
        assertFalse(firstScope.idempotentReplay());
        assertEquals(ConsentScopeEnforcementDecision.Outcome.GRANTED, firstScope.decision().outcome());
        assertEquals("idem-scope-001", firstScope.idempotencyKey());
        assertEquals(firstScope.auditEntry().auditId(), firstScope.originalAuditId());

        // Repeat with same key and differently-cased/padded scope -> canonical fingerprint match
        EnforceConsentScopeUseCase.IdempotentScopeResult replayScope = service.enforceScopeIdempotent(
                consent.consentId(), " BALANCES ", token, "ix-130-2", " idem-scope-001 ");
        assertTrue(replayScope.idempotentReplay());
        assertEquals(firstScope.decisionId(), replayScope.decisionId());
        assertEquals(firstScope.originalAuditId(), replayScope.originalAuditId());
        assertEquals(firstScope.payloadFingerprint(), replayScope.payloadFingerprint());
        assertEquals(firstScope.decision(), replayScope.decision());
        assertNotEquals(firstScope.auditEntry().auditId(), replayScope.auditEntry().auditId());
        assertEquals(ConsentScopeEnforcementDecision.Outcome.IDEMPOTENT_REPLAY, replayScope.auditEntry().outcome());
        assertEquals("CONSENT_SCOPE_IDEMPOTENT_REPLAY", replayScope.auditEntry().reasonCode());

        // Balance read idempotency: downstream AispDataPort must be invoked exactly once
        EnforceConsentScopeUseCase.IdempotentBalanceResult firstBalances = service.enforceAndReadBalancesIdempotent(
                consent.consentId(), "OPF-ACC-001", token, "ix-130-bal-1", "idem-bal-001");
        assertFalse(firstBalances.idempotentReplay());
        assertFalse(firstBalances.balances().isEmpty());
        assertEquals(1, countingAispDataPort.balanceReadCount());

        EnforceConsentScopeUseCase.IdempotentBalanceResult replayBalances = service.enforceAndReadBalancesIdempotent(
                consent.consentId(), "OPF-ACC-001", token, "ix-130-bal-2", "idem-bal-001");
        assertTrue(replayBalances.idempotentReplay());
        assertEquals(firstBalances.decisionId(), replayBalances.decisionId());
        assertEquals(firstBalances.originalAuditId(), replayBalances.originalAuditId());
        assertEquals(firstBalances.balances(), replayBalances.balances());
        assertEquals(1, countingAispDataPort.balanceReadCount());

        assertTrue(service.verifyAuditIntegrity());
        assertEquals(4, service.getAuditTrail(consent.consentId()).size());
    }

    @Test
    void rejectsPayloadConflictsWithConflictFlagAndIsolatesKeysPerClient() {
        Consent consent = consentService.createConsent("accounts balances", Duration.ofHours(1));
        consentService.authorizeConsent(consent.consentId());

        ConsentTokenContext clientAToken = ConsentTokenContext.authenticated(
                "tpp-client-a",
                Set.of("openfinance:accounts.read", "accounts", "balances"),
                consent.consentId(),
                BASE_TIME.plusSeconds(600),
                true
        );
        ConsentTokenContext clientBToken = ConsentTokenContext.authenticated(
                "tpp-client-b",
                Set.of("openfinance:accounts.read", "accounts", "balances"),
                consent.consentId(),
                BASE_TIME.plusSeconds(600),
                true
        );

        EnforceConsentScopeUseCase.IdempotentScopeResult initialA = service.enforceScopeIdempotent(
                consent.consentId(), "accounts", clientAToken, "ix-a-1", "shared-idem-key");
        assertFalse(initialA.idempotentReplay());

        // Same client + same key + different scope -> conflict (HTTP 409)
        ConsentScopeEnforcementException scopeConflict = assertThrows(ConsentScopeEnforcementException.class, () ->
                service.enforceScopeIdempotent(
                        consent.consentId(), "balances", clientAToken, "ix-a-conflict", "shared-idem-key"));
        assertEquals("IDEMPOTENCY_PAYLOAD_CONFLICT", scopeConflict.reasonCode());
        assertTrue(scopeConflict.isConflict());
        assertNotNull(scopeConflict.auditId());
        assertEquals(64, scopeConflict.entryHash().length());

        // Same client + same key + different operation (balances read vs scope enforce) -> conflict (HTTP 409)
        ConsentScopeEnforcementException opConflict = assertThrows(ConsentScopeEnforcementException.class, () ->
                service.enforceAndReadBalancesIdempotent(
                        consent.consentId(), "OPF-ACC-001", clientAToken, "ix-a-op-conflict", "shared-idem-key"));
        assertEquals("IDEMPOTENCY_PAYLOAD_CONFLICT", opConflict.reasonCode());
        assertTrue(opConflict.isConflict());

        // Different client using the exact same idempotency key gets an independent decision (no receipt harvesting)
        EnforceConsentScopeUseCase.IdempotentScopeResult initialB = service.enforceScopeIdempotent(
                consent.consentId(), "balances", clientBToken, "ix-b-1", "shared-idem-key");
        assertFalse(initialB.idempotentReplay());
        assertNotEquals(initialA.decisionId(), initialB.decisionId());

        // Original client A record remains intact and uncorrupted
        ConsentScopeIdempotencyRecord storedA =
                idempotencyAdapter.findByClientAndKey("tpp-client-a", "shared-idem-key").orElseThrow();
        assertEquals(initialA.decisionId(), storedA.decisionId());
        assertEquals("accounts", storedA.requestedScope());

        // Balance key conflict on different accountId
        service.enforceAndReadBalancesIdempotent(
                consent.consentId(), "OPF-ACC-001", clientAToken, "ix-bal-a1", "idem-bal-conflict");
        ConsentScopeEnforcementException balConflict = assertThrows(ConsentScopeEnforcementException.class, () ->
                service.enforceAndReadBalancesIdempotent(
                        consent.consentId(), "OPF-ACC-002", clientAToken, "ix-bal-a2", "idem-bal-conflict"));
        assertEquals("IDEMPOTENCY_PAYLOAD_CONFLICT", balConflict.reasonCode());
        assertTrue(balConflict.isConflict());

        assertTrue(service.verifyAuditIntegrity());
    }

    @Test
    void failsClosedBeforeReplayWhenConsentRevokedExpiredOrInputsMalformedWithZeroCorruption() {
        Consent consent = consentService.createConsent("accounts balances", Duration.ofMinutes(15));
        consentService.authorizeConsent(consent.consentId());

        ConsentTokenContext validToken = ConsentTokenContext.authenticated(
                "tpp-failclosed",
                Set.of("openfinance:accounts.read", "accounts", "balances"),
                consent.consentId(),
                BASE_TIME.plusSeconds(600),
                true
        );

        // Malformed idempotency keys fail closed and store nothing
        assertEquals("INVALID_IDEMPOTENCY_KEY", assertThrows(ConsentScopeEnforcementException.class, () ->
                service.enforceScopeIdempotent(consent.consentId(), "balances", validToken, "ix-k1", null)).reasonCode());
        assertEquals("INVALID_IDEMPOTENCY_KEY", assertThrows(ConsentScopeEnforcementException.class, () ->
                service.enforceScopeIdempotent(consent.consentId(), "balances", validToken, "ix-k2", "   ")).reasonCode());
        assertEquals("INVALID_IDEMPOTENCY_KEY", assertThrows(ConsentScopeEnforcementException.class, () ->
                service.enforceScopeIdempotent(consent.consentId(), "balances", validToken, "ix-k3", "a".repeat(129))).reasonCode());
        assertEquals("INVALID_IDEMPOTENCY_KEY", assertThrows(ConsentScopeEnforcementException.class, () ->
                service.enforceScopeIdempotent(consent.consentId(), "balances", validToken, "ix-k4", "bad\r\nkey")).reasonCode());
        assertEquals("INVALID_IDEMPOTENCY_KEY", assertThrows(ConsentScopeEnforcementException.class, () ->
                service.enforceScopeIdempotent(consent.consentId(), "balances", validToken, "ix-k5", "bad\u007fkey")).reasonCode());
        assertTrue(ConsentScopeIdempotencyRecord.isValidIdempotencyKey("a".repeat(128)));

        // Blank accountId fails closed
        assertEquals("INVALID_ACCOUNT_REQUEST", assertThrows(ConsentScopeEnforcementException.class, () ->
                service.enforceAndReadBalancesIdempotent(consent.consentId(), "  ", validToken, "ix-acc", "idem-acc-1")).reasonCode());
        assertTrue(idempotencyAdapter.findByClientAndKey("tpp-failclosed", "idem-acc-1").isEmpty());

        // Missing clientId on authenticated token fails closed
        ConsentTokenContext missingClientToken = ConsentTokenContext.authenticated(
                " ",
                Set.of("balances"),
                consent.consentId(),
                BASE_TIME.plusSeconds(600),
                true
        );
        assertEquals("TOKEN_CLIENT_ID_MISSING", assertThrows(ConsentScopeEnforcementException.class, () ->
                service.enforceScopeIdempotent(consent.consentId(), "balances", missingClientToken, "ix-nc", "idem-nc-1")).reasonCode());

        // Unknown account throws 404 and does NOT store an idempotency entry
        assertThrows(AispAccountNotFoundException.class, () ->
                service.enforceAndReadBalancesIdempotent(consent.consentId(), "OPF-ACC-MISSING", validToken, "ix-404", "idem-404-1"));
        assertTrue(idempotencyAdapter.findByClientAndKey("tpp-failclosed", "idem-404-1").isEmpty());

        // Establish a valid idempotent decision first
        EnforceConsentScopeUseCase.IdempotentScopeResult granted = service.enforceScopeIdempotent(
                consent.consentId(), "balances", validToken, "ix-ok", "idem-revoke-test");
        assertFalse(granted.idempotentReplay());

        // Revoking the consent MUST block even an identical idempotent replay fail-closed!
        consentService.revokeConsent(consent.consentId());
        ConsentScopeEnforcementException revokedReplay = assertThrows(ConsentScopeEnforcementException.class, () ->
                service.enforceScopeIdempotent(consent.consentId(), "balances", validToken, "ix-rev-replay", "idem-revoke-test"));
        assertEquals("CONSENT_REVOKED", revokedReplay.reasonCode());
        assertFalse(revokedReplay.isConflict());

        // Expired consent MUST also block idempotent replay fail-closed!
        Consent expiringConsent = consentService.createConsent("accounts balances", Duration.ofMinutes(10));
        consentService.authorizeConsent(expiringConsent.consentId());
        ConsentTokenContext expConsentToken = ConsentTokenContext.authenticated(
                "tpp-failclosed",
                Set.of("accounts", "balances"),
                expiringConsent.consentId(),
                BASE_TIME.plus(Duration.ofHours(2)),
                true
        );
        service.enforceScopeIdempotent(expiringConsent.consentId(), "balances", expConsentToken, "ix-exp-1", "idem-exp-key");

        ConsentScopeEnforcementService laterService = new ConsentScopeEnforcementService(
                consentRepository,
                countingAispDataPort,
                auditAdapter,
                idempotencyAdapter,
                Clock.fixed(BASE_TIME.plus(Duration.ofMinutes(20)), ZoneOffset.UTC)
        );
        ConsentScopeEnforcementException expiredReplay = assertThrows(ConsentScopeEnforcementException.class, () ->
                laterService.enforceScopeIdempotent(expiringConsent.consentId(), "balances", expConsentToken, "ix-exp-2", "idem-exp-key"));
        assertEquals("CONSENT_EXPIRED", expiredReplay.reasonCode());
        assertFalse(expiredReplay.isConflict());

        // Legacy 4-arg constructor without idempotencyPort fails explicitly on idempotent invocation
        ConsentScopeEnforcementService legacyService = new ConsentScopeEnforcementService(
                consentRepository,
                countingAispDataPort,
                auditAdapter,
                Clock.fixed(BASE_TIME, ZoneOffset.UTC)
        );
        assertThrows(IllegalStateException.class, () ->
                legacyService.enforceScopeIdempotent(consent.consentId(), "balances", validToken, "ix-leg", "idem-leg"));
        assertThrows(IllegalStateException.class, () ->
                legacyService.enforceAndReadBalancesIdempotent(consent.consentId(), "OPF-ACC-001", validToken, "ix-leg2", "idem-leg"));

        assertTrue(service.verifyAuditIntegrity());
    }

    @Test
    void resolvesConcurrentDuplicateIdempotencyKeysAtomicallyWithSinglePrimaryDecision() throws Exception {
        Consent consent = consentService.createConsent("accounts balances", Duration.ofHours(1));
        consentService.authorizeConsent(consent.consentId());
        ConsentTokenContext token = ConsentTokenContext.authenticated(
                "tpp-conc-130",
                Set.of("openfinance:accounts.read", "balances"),
                consent.consentId(),
                BASE_TIME.plusSeconds(600),
                true
        );

        int threads = 8;
        CountDownLatch gate = new CountDownLatch(1);
        List<EnforceConsentScopeUseCase.IdempotentBalanceResult> results = new ArrayList<>();
        try (ExecutorService pool = Executors.newFixedThreadPool(threads)) {
            List<Future<EnforceConsentScopeUseCase.IdempotentBalanceResult>> futures = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                final String ix = "ix-conc-130-" + i;
                futures.add(pool.submit(() -> {
                    gate.await();
                    return service.enforceAndReadBalancesIdempotent(
                            consent.consentId(), "OPF-ACC-001", token, ix, "idem-concurrent-key");
                }));
            }
            gate.countDown();
            for (Future<EnforceConsentScopeUseCase.IdempotentBalanceResult> future : futures) {
                results.add(future.get());
            }
        }

        long initialCount = results.stream().filter(r -> !r.idempotentReplay()).count();
        long replayCount = results.stream().filter(EnforceConsentScopeUseCase.IdempotentBalanceResult::idempotentReplay).count();
        assertEquals(1L, initialCount);
        assertEquals(threads - 1L, replayCount);
        assertEquals(1L, results.stream().map(EnforceConsentScopeUseCase.IdempotentBalanceResult::decisionId).distinct().count());
        assertEquals(1, countingAispDataPort.balanceReadCount());
        assertTrue(service.verifyAuditIntegrity());
        assertEquals(threads, service.getAuditTrail(consent.consentId()).size());
    }

    @Test
    void validatesDomainRecordInvariantsAndCanonicalFingerprintNormalization() {
        String fp1 = ConsentScopeIdempotencyRecord.computePayloadFingerprint(
                "ENFORCE_SCOPE", "c-1", "balances", "", "client-1");
        String fp2 = ConsentScopeIdempotencyRecord.computePayloadFingerprint(
                " ENFORCE_SCOPE ", " c-1 ", " balances ", null, " client-1 ");
        String fp3 = ConsentScopeIdempotencyRecord.computePayloadFingerprint(
                "ENFORCE_SCOPE", "c-1", "accounts", "", "client-1");
        assertEquals(fp1, fp2);
        assertEquals(64, fp1.length());
        assertNotEquals(fp1, fp3);

        ConsentScopeEnforcementDecision decision = new ConsentScopeEnforcementDecision(
                ConsentScopeEnforcementDecision.Outcome.GRANTED,
                "CONSENT_SCOPE_GRANTED",
                "c-1",
                "balances",
                "accounts balances",
                "client-1",
                "ix-1",
                BASE_TIME
        );
        ConsentScopeIdempotencyRecord recordWithNullBalances = new ConsentScopeIdempotencyRecord(
                "dec-1", "client-1", "key-1", "ENFORCE_SCOPE", "c-1", "balances", "",
                fp1, decision, "aud-1", "h".repeat(64), null, BASE_TIME
        );
        assertTrue(recordWithNullBalances.balanceSnapshot().isEmpty());

        ConsentScopeEnforcementException nonConflictEx = new ConsentScopeEnforcementException(
                "CONSENT_SCOPE_INSUFFICIENT", "Denied", "aud-4arg", "h".repeat(64));
        assertEquals("CONSENT_SCOPE_INSUFFICIENT", nonConflictEx.reasonCode());
        assertEquals("aud-4arg", nonConflictEx.auditId());
        assertEquals("h".repeat(64), nonConflictEx.entryHash());
        assertFalse(nonConflictEx.isConflict());

        // Null boundConsentId branch fails closed with TOKEN_CONSENT_MISMATCH
        Consent consent = consentService.createConsent("accounts", Duration.ofHours(1));
        consentService.authorizeConsent(consent.consentId());
        ConsentTokenContext nullBoundToken = ConsentTokenContext.authenticated(
                "tpp-null-bound", Set.of("accounts"), null, BASE_TIME.plusSeconds(600), true);
        assertEquals("TOKEN_CONSENT_MISMATCH", assertThrows(ConsentScopeEnforcementException.class, () ->
                service.enforceScopeIdempotent(consent.consentId(), "accounts", nullBoundToken, "ix-nb", "idem-nb")).reasonCode());
    }

    private static final class CountingAispDataPort implements AispDataPort {
        private final AispDataPort delegate;
        private final AtomicInteger balanceReads = new AtomicInteger();

        private CountingAispDataPort(AispDataPort delegate) {
            this.delegate = delegate;
        }

        @Override
        public List<AispAccount> findAccounts(int limit) {
            return delegate.findAccounts(limit);
        }

        @Override
        public Optional<AispAccount> findAccountById(String accountId) {
            return delegate.findAccountById(accountId);
        }

        @Override
        public List<AispBalance> findBalances(String accountId, int limit) {
            balanceReads.incrementAndGet();
            return delegate.findBalances(accountId, limit);
        }

        @Override
        public List<AispTransaction> findTransactions(String accountId, int limit) {
            return delegate.findTransactions(accountId, limit);
        }

        int balanceReadCount() {
            return balanceReads.get();
        }
    }
}
