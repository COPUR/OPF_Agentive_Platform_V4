package com.xbank.opf.party.application.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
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
import com.xbank.opf.party.domain.model.ConsentEnforcementFailureCategory;
import com.xbank.opf.party.domain.model.ConsentIdempotencyDisabledException;
import com.xbank.opf.party.domain.model.ConsentIdempotencyRecordNotFoundException;
import com.xbank.opf.party.domain.model.ConsentObservabilitySnapshot;
import com.xbank.opf.party.domain.model.ConsentScopeEnforcementDecision;
import com.xbank.opf.party.domain.model.ConsentScopeEnforcementException;
import com.xbank.opf.party.domain.model.ConsentScopeIdempotencyConflictException;
import com.xbank.opf.party.domain.model.ConsentScopeIdempotencyRecord;
import com.xbank.opf.party.domain.model.ConsentStatus;
import com.xbank.opf.party.domain.model.ConsentTokenContext;
import com.xbank.opf.party.domain.port.out.AispDataPort;
import com.xbank.opf.party.domain.port.out.ConsentRepositoryPort;
import com.xbank.opf.party.domain.port.out.ConsentScopeIdempotencyPort;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryAispDataAdapter;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryConsentRepository;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryConsentScopeAuditAdapter;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryConsentScopeIdempotencyAdapter;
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
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.context.properties.bind.validation.BindValidationException;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.validation.autoconfigure.ValidationAutoConfiguration;
import org.springframework.context.annotation.Configuration;

/**
 * Unit, domain, concurrency, kill-switch, Twelve-Factor config, and Layer 1 I/O budget tests for OPF-149.
 */
class ConsentScopeIdempotencyTest {

    private static final Instant BASE_TIME = Instant.parse("2027-01-02T15:30:00Z");
    private static final String VALID_TRACEPARENT = "00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01";

    private InMemoryConsentRepository consentRepository;
    private ConsentManagementService consentService;
    private InMemoryConsentScopeAuditAdapter auditAdapter;
    private InMemoryConsentScopeObservabilityAdapter observabilityAdapter;
    private InMemoryConsentScopeIdempotencyAdapter idempotencyAdapter;
    private AtomicInteger balanceFetches;
    private ConsentScopeEnforcementService service;

    @BeforeEach
    void setUp() {
        Clock fixedClock = Clock.fixed(BASE_TIME, ZoneOffset.UTC);
        consentRepository = new InMemoryConsentRepository();
        consentService = new ConsentManagementService(consentRepository, fixedClock, Duration.ofMinutes(30));
        auditAdapter = new InMemoryConsentScopeAuditAdapter();
        observabilityAdapter = new InMemoryConsentScopeObservabilityAdapter();
        idempotencyAdapter = new InMemoryConsentScopeIdempotencyAdapter(64);
        balanceFetches = new AtomicInteger();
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
                balanceFetches.incrementAndGet();
                return delegateAisp.findBalances(accountId, limit);
            }

            @Override
            public List<AispTransaction> findTransactions(String accountId, int limit) {
                return delegateAisp.findTransactions(accountId, limit);
            }
        };
        service = new ConsentScopeEnforcementService(
                consentRepository,
                countingAisp,
                auditAdapter,
                observabilityAdapter,
                idempotencyAdapter,
                fixedClock,
                true,
                50,
                0.50d,
                4,
                true,
                Duration.ofMinutes(30),
                false
        );
    }

    @Test
    void validatesKeysCanonicalFingerprintsFailureTaxonomyAndDomainInvariants() {
        assertTrue(ConsentScopeIdempotencyRecord.isValidKey("idem-149_a:b.c"));
        assertFalse(ConsentScopeIdempotencyRecord.isValidKey(null));
        assertFalse(ConsentScopeIdempotencyRecord.isValidKey(""));
        assertFalse(ConsentScopeIdempotencyRecord.isValidKey("   "));
        assertFalse(ConsentScopeIdempotencyRecord.isValidKey("key with spaces"));
        assertFalse(ConsentScopeIdempotencyRecord.isValidKey("key\r\ninjected"));
        assertFalse(ConsentScopeIdempotencyRecord.isValidKey("k".repeat(129)));

        // Canonical SHA-256 fingerprint normalizes multi-scope order and whitespace
        String fp1 = ConsentScopeIdempotencyRecord.computePayloadFingerprint(
                "ENFORCE_SCOPE", "c-1", "balances accounts", null, 1L);
        String fp2 = ConsentScopeIdempotencyRecord.computePayloadFingerprint(
                "ENFORCE_SCOPE", "c-1", "  accounts   balances ", null, 1L);
        String fpDiffScope = ConsentScopeIdempotencyRecord.computePayloadFingerprint(
                "ENFORCE_SCOPE", "c-1", "accounts", null, 1L);
        String fpDiffOp = ConsentScopeIdempotencyRecord.computePayloadFingerprint(
                "REVOKE_CONSENT", "c-1", "accounts balances", null, 1L);
        String fpDiffVersion = ConsentScopeIdempotencyRecord.computePayloadFingerprint(
                "ENFORCE_SCOPE", "c-1", "accounts balances", null, 2L);
        String fpDiffAccount = ConsentScopeIdempotencyRecord.computePayloadFingerprint(
                "ENFORCE_BALANCES", "c-1", "balances", "OPF-ACC-002", 1L);
        assertEquals(64, fp1.length());
        assertEquals(fp1, fp2);
        assertNotEquals(fp1, fpDiffScope);
        assertNotEquals(fp1, fpDiffOp);
        assertNotEquals(fp1, fpDiffVersion);
        assertNotEquals(fp1, fpDiffAccount);

        // Failure taxonomy classification for OPF-149 codes
        assertEquals(ConsentEnforcementFailureCategory.NONE,
                ConsentEnforcementFailureCategory.classify("CONSENT_SCOPE_IDEMPOTENT_REPLAY"));
        assertEquals(ConsentEnforcementFailureCategory.NONE,
                ConsentEnforcementFailureCategory.classify("CONSENT_REVOCATION_IDEMPOTENT_REPLAY"));
        assertEquals(ConsentEnforcementFailureCategory.IDEMPOTENCY_CONFLICT,
                ConsentEnforcementFailureCategory.classify("IDEMPOTENCY_PAYLOAD_CONFLICT"));
        assertEquals(409, ConsentEnforcementFailureCategory.IDEMPOTENCY_CONFLICT.httpStatus());
        assertFalse(ConsentEnforcementFailureCategory.IDEMPOTENCY_CONFLICT.retryable());
        assertEquals(ConsentEnforcementFailureCategory.CONCURRENCY_CONFLICT,
                ConsentEnforcementFailureCategory.classify("IDEMPOTENCY_IN_PROGRESS"));
        assertEquals(ConsentEnforcementFailureCategory.VALIDATION_FAILURE,
                ConsentEnforcementFailureCategory.classify("INVALID_IDEMPOTENCY_KEY"));
        assertEquals(ConsentEnforcementFailureCategory.VALIDATION_FAILURE,
                ConsentEnforcementFailureCategory.classify("IDEMPOTENCY_KEY_REQUIRED"));
        assertEquals(ConsentEnforcementFailureCategory.RESOURCE_NOT_FOUND,
                ConsentEnforcementFailureCategory.classify("IDEMPOTENCY_RECORD_NOT_FOUND"));
        assertEquals(ConsentEnforcementFailureCategory.SYSTEM_FAILURE,
                ConsentEnforcementFailureCategory.classify("CONSENT_IDEMPOTENCY_DISABLED"));

        // Domain record validation and replay projection
        ConsentScopeIdempotencyRecord rec = new ConsentScopeIdempotencyRecord(
                "tpp-1", "idem-1", "ENFORCE_SCOPE", "c-1", "balances", "accounts balances", null, 1L,
                fp1, ConsentScopeEnforcementDecision.Outcome.GRANTED, "CONSENT_SCOPE_GRANTED",
                ConsentStatus.AUTHORISED, 1L, "aud-1", "hash-1", null, 0L,
                BASE_TIME, BASE_TIME.plusSeconds(60), null
        );
        assertFalse(rec.isExpiredAt(BASE_TIME));
        assertFalse(rec.isExpiredAt(BASE_TIME.plusSeconds(59)));
        assertTrue(rec.isExpiredAt(BASE_TIME.plusSeconds(60)));
        ConsentScopeIdempotencyRecord replayed = rec.withReplayRecorded(BASE_TIME.plusSeconds(10));
        assertEquals(1L, replayed.replayCount());
        assertEquals(BASE_TIME.plusSeconds(10), replayed.lastReplayedAt());

        assertThrows(IllegalArgumentException.class, () -> new ConsentScopeIdempotencyRecord(
                "tpp-1", "bad key", "ENFORCE_SCOPE", "c-1", "balances", "accounts balances", null, 1L,
                fp1, ConsentScopeEnforcementDecision.Outcome.GRANTED, "CONSENT_SCOPE_GRANTED",
                ConsentStatus.AUTHORISED, 1L, "aud-1", "hash-1", List.of(), 0L,
                BASE_TIME, BASE_TIME.plusSeconds(60), null));
        assertThrows(IllegalArgumentException.class, () -> new ConsentScopeIdempotencyRecord(
                "tpp-1", "idem-1", "ENFORCE_SCOPE", "c-1", "balances", "accounts balances", null, 1L,
                fp1, ConsentScopeEnforcementDecision.Outcome.GRANTED, "CONSENT_SCOPE_GRANTED",
                ConsentStatus.AUTHORISED, 1L, "aud-1", "hash-1", List.of(), -1L,
                BASE_TIME, BASE_TIME.plusSeconds(60), null));
        assertThrows(IllegalArgumentException.class, () -> new ConsentScopeIdempotencyRecord(
                "tpp-1", "idem-1", "ENFORCE_SCOPE", "c-1", "balances", "accounts balances", null, 1L,
                fp1, ConsentScopeEnforcementDecision.Outcome.GRANTED, "CONSENT_SCOPE_GRANTED",
                ConsentStatus.AUTHORISED, 1L, "aud-1", "hash-1", List.of(), 0L,
                BASE_TIME, BASE_TIME, null));

        // Domain exceptions
        ConsentScopeIdempotencyConflictException confEx = new ConsentScopeIdempotencyConflictException(
                "IDEMPOTENCY_PAYLOAD_CONFLICT", "Mismatch", "aud-1", "hash-1", "idem-1", fp1, fpDiffScope, VALID_TRACEPARENT);
        assertEquals("idem-1", confEx.idempotencyKey());
        assertEquals(fp1, confEx.expectedFingerprint());
        assertEquals(fpDiffScope, confEx.actualFingerprint());
        assertFalse(confEx.retryable());
        assertEquals(ConsentEnforcementFailureCategory.IDEMPOTENCY_CONFLICT, confEx.failureCategory());

        ConsentIdempotencyDisabledException disEx = new ConsentIdempotencyDisabledException("disabled");
        assertEquals("CONSENT_IDEMPOTENCY_DISABLED", disEx.reasonCode());
        ConsentIdempotencyRecordNotFoundException nfEx = new ConsentIdempotencyRecordNotFoundException("not found");
        assertEquals("IDEMPOTENCY_RECORD_NOT_FOUND", nfEx.reasonCode());

        // Adapter bounds, default constructor, expiry pruning & noop port
        assertThrows(IllegalArgumentException.class, () -> new InMemoryConsentScopeIdempotencyAdapter(0));
        assertThrows(IllegalArgumentException.class, () -> new InMemoryConsentScopeIdempotencyAdapter(100_001));
        InMemoryConsentScopeIdempotencyAdapter defaultAdapter = new InMemoryConsentScopeIdempotencyAdapter();
        assertEquals(0, defaultAdapter.size());
        assertTrue(defaultAdapter.recordReplay("tpp-1", "missing-key", BASE_TIME).isEmpty());
        ConsentScopeIdempotencyPort.ReserveResult rInit = defaultAdapter.tryReserve("tpp-1", "k-exp", fp1, BASE_TIME);
        defaultAdapter.commit("tpp-1", "k-exp", rInit.reservationToken(), rec);
        defaultAdapter.commit("tpp-1", "k-exp", rInit.reservationToken(), rec);
        assertEquals(1, defaultAdapter.size());
        assertTrue(defaultAdapter.recordReplay("tpp-1", "k-exp", BASE_TIME.plusSeconds(120)).isEmpty());
        assertEquals(0, defaultAdapter.size());
        ConsentScopeIdempotencyPort.ReserveResult rExp2 = defaultAdapter.tryReserve("tpp-1", "k-exp2", fp1, BASE_TIME);
        defaultAdapter.commit("tpp-1", "k-exp2", rExp2.reservationToken(), rec);
        assertTrue(defaultAdapter.find("tpp-1", "k-exp2", BASE_TIME.plusSeconds(120)).isEmpty());
        assertEquals(0, defaultAdapter.size());

        // Blank scope fingerprint and backward-compatible 4-arg RevocationResult constructor
        assertEquals(64, ConsentScopeIdempotencyRecord.computePayloadFingerprint(
                "REVOKE_CONSENT", "c-1", "   ", null, null).length());
        EnforceConsentScopeUseCase.RevocationResult legacyRev =
                new EnforceConsentScopeUseCase.RevocationResult("c-1", ConsentStatus.REVOKED, 2L, null);
        assertFalse(legacyRev.idempotentReplay());
        assertNull(legacyRev.idempotencyKey());
        assertNull(legacyRev.originalAuditId());

        ConsentScopeIdempotencyPort noop = ConsentScopeIdempotencyPort.noop();
        ConsentScopeIdempotencyPort.ReserveResult noopRes = noop.tryReserve("tpp-1", "k1", fp1, BASE_TIME);
        assertEquals(ConsentScopeIdempotencyPort.ReserveStatus.RESERVED, noopRes.status());
        assertEquals(rec, noop.commit("tpp-1", "k1", noopRes.reservationToken(), rec));
        noop.releaseReservation("tpp-1", "k1", noopRes.reservationToken());
        assertTrue(noop.recordReplay("tpp-1", "k1", BASE_TIME).isEmpty());
        assertTrue(noop.find("tpp-1", "k1", BASE_TIME).isEmpty());
        assertEquals(0, noop.size());
    }

    @Test
    void handlesIdempotentReplayForScopeBalancesAndRevocationWithoutDuplicateSideEffects() {
        Consent consent = consentService.authorizeConsent(
                consentService.createConsent("accounts balances", Duration.ofHours(1)).consentId());
        ConsentTokenContext token = ConsentTokenContext.authenticated(
                "tpp-149-01",
                Set.of("openfinance:accounts.read", "accounts", "balances"),
                consent.consentId(),
                BASE_TIME.plusSeconds(1200),
                true
        );

        // 1. Scope enforcement initial + canonical multi-scope replay
        EnforceConsentScopeUseCase.EnforcedScopeResult s1 = service.enforceScope(
                consent.consentId(), "accounts balances", token, "ix-149-s1", 1L, VALID_TRACEPARENT, "idem-scope-1");
        EnforceConsentScopeUseCase.EnforcedScopeResult s2 = service.enforceScope(
                consent.consentId(), "balances accounts", token, "ix-149-s2", 1L, VALID_TRACEPARENT, "idem-scope-1");
        assertFalse(s1.idempotentReplay());
        assertTrue(s2.idempotentReplay());
        assertEquals("idem-scope-1", s1.idempotencyKey());
        assertEquals("idem-scope-1", s2.idempotencyKey());
        assertEquals(s1.auditEntry().auditId(), s2.originalAuditId());
        assertEquals("CONSENT_SCOPE_IDEMPOTENT_REPLAY", s2.auditEntry().reasonCode());

        // 2. Balance read initial + replay uses cached balances (zero duplicate AispDataPort fetch)
        EnforceConsentScopeUseCase.EnforcedBalanceResult b1 = service.enforceAndReadBalances(
                consent.consentId(), "OPF-ACC-001", token, "ix-149-b1", 1L, VALID_TRACEPARENT, "idem-bal-1");
        EnforceConsentScopeUseCase.EnforcedBalanceResult b2 = service.enforceAndReadBalances(
                consent.consentId(), "OPF-ACC-001", token, "ix-149-b2", 1L, VALID_TRACEPARENT, "idem-bal-1");
        assertFalse(b1.idempotentReplay());
        assertTrue(b2.idempotentReplay());
        assertEquals(b1.balances(), b2.balances());
        assertEquals(b1.auditEntry().auditId(), b2.originalAuditId());
        assertEquals(1, balanceFetches.get());

        // Lookup committed record for same client & consent returns replayCount == 1
        ConsentScopeIdempotencyRecord storedBal = service
                .getIdempotencyRecord(consent.consentId(), "idem-bal-1", token)
                .orElseThrow();
        assertEquals(1L, storedBal.replayCount());
        assertEquals("ENFORCE_BALANCES", storedBal.operation());
        assertEquals("OPF-ACC-001", storedBal.accountId());

        // 3. Missing account fails with AispAccountNotFoundException and releases reservation cleanly
        assertThrows(AispAccountNotFoundException.class, () -> service.enforceAndReadBalances(
                consent.consentId(), "OPF-ACC-MISSING", token, "ix-149-404", 1L, VALID_TRACEPARENT, "idem-bal-404"));
        assertTrue(idempotencyAdapter.find("tpp-149-01", "idem-bal-404", BASE_TIME).isEmpty());

        // 4. Atomic revocation initial + retry returns REVOKED v2 without re-mutating consent
        EnforceConsentScopeUseCase.RevocationResult r1 = service.revokeConsent(
                consent.consentId(), 1L, token, "ix-149-rev-1", VALID_TRACEPARENT, "idem-rev-1");
        EnforceConsentScopeUseCase.RevocationResult r2 = service.revokeConsent(
                consent.consentId(), 1L, token, "ix-149-rev-2", VALID_TRACEPARENT, "idem-rev-1");
        assertFalse(r1.idempotentReplay());
        assertTrue(r2.idempotentReplay());
        assertEquals(ConsentStatus.REVOKED, r1.status());
        assertEquals(ConsentStatus.REVOKED, r2.status());
        assertEquals(2L, r1.consentVersion());
        assertEquals(2L, r2.consentVersion());
        assertEquals(r1.auditEntry().auditId(), r2.originalAuditId());

        // Different key on already-revoked consent still fails closed with CONSENT_REVOKED
        ConsentScopeEnforcementException secondKeyRevoke = assertThrows(ConsentScopeEnforcementException.class, () ->
                service.revokeConsent(consent.consentId(), 2L, token, "ix-149-rev-3", VALID_TRACEPARENT, "idem-rev-other"));
        assertEquals("CONSENT_REVOKED", secondKeyRevoke.reasonCode());

        // Post-revocation balance retry using earlier key fails closed with CONSENT_REVOKED
        ConsentScopeEnforcementException postRevokeReplay = assertThrows(ConsentScopeEnforcementException.class, () ->
                service.enforceAndReadBalances(
                        consent.consentId(), "OPF-ACC-001", token, "ix-149-post-rev", 1L, VALID_TRACEPARENT, "idem-bal-1"));
        assertEquals("CONSENT_REVOKED", postRevokeReplay.reasonCode());
        assertTrue(service.verifyAuditIntegrity());
    }

    @Test
    void enforcesPayloadConflictsInProgressConflictsClientIsolationInvalidKeysAndKillSwitch() {
        Consent c1 = consentService.authorizeConsent(
                consentService.createConsent("accounts balances", Duration.ofHours(1)).consentId());
        Consent c2 = consentService.authorizeConsent(
                consentService.createConsent("accounts balances", Duration.ofHours(1)).consentId());
        ConsentTokenContext tpp1C1 = ConsentTokenContext.authenticated(
                "tpp-alpha", Set.of("accounts", "balances"), c1.consentId(), BASE_TIME.plusSeconds(1200), true);
        ConsentTokenContext tpp1C2 = ConsentTokenContext.authenticated(
                "tpp-alpha", Set.of("accounts", "balances"), c2.consentId(), BASE_TIME.plusSeconds(1200), true);
        ConsentTokenContext tpp2C1 = ConsentTokenContext.authenticated(
                "tpp-beta", Set.of("accounts", "balances"), c1.consentId(), BASE_TIME.plusSeconds(1200), true);

        // 1. Invalid idempotency key fails closed before repository lookup
        ConsentScopeEnforcementException badKey = assertThrows(ConsentScopeEnforcementException.class, () ->
                service.enforceScope(c1.consentId(), "balances", tpp1C1, "ix-bad-key", 1L, VALID_TRACEPARENT, "bad key!@#"));
        assertEquals("INVALID_IDEMPOTENCY_KEY", badKey.reasonCode());

        // 2. Commit key on c1, then conflict on different scope, different account, different consent, different op
        service.enforceScope(c1.consentId(), "balances", tpp1C1, "ix-commit", 1L, VALID_TRACEPARENT, "idem-c-1");

        ConsentScopeIdempotencyConflictException diffScope = assertThrows(ConsentScopeIdempotencyConflictException.class, () ->
                service.enforceScope(c1.consentId(), "accounts", tpp1C1, "ix-diff-sc", 1L, VALID_TRACEPARENT, "idem-c-1"));
        assertEquals("IDEMPOTENCY_PAYLOAD_CONFLICT", diffScope.reasonCode());
        assertFalse(diffScope.retryable());

        ConsentScopeIdempotencyConflictException diffConsent = assertThrows(ConsentScopeIdempotencyConflictException.class, () ->
                service.enforceScope(c2.consentId(), "balances", tpp1C2, "ix-diff-c", 1L, VALID_TRACEPARENT, "idem-c-1"));
        assertEquals("IDEMPOTENCY_PAYLOAD_CONFLICT", diffConsent.reasonCode());

        ConsentScopeIdempotencyConflictException diffOp = assertThrows(ConsentScopeIdempotencyConflictException.class, () ->
                service.revokeConsent(c1.consentId(), 1L, tpp1C1, "ix-diff-op", VALID_TRACEPARENT, "idem-c-1"));
        assertEquals("IDEMPOTENCY_PAYLOAD_CONFLICT", diffOp.reasonCode());

        // 3. Cross-client isolation: tpp-beta cannot inspect tpp-alpha's record or collide with it
        assertTrue(service.getIdempotencyRecord(c1.consentId(), "idem-c-1", tpp2C1).isEmpty());
        assertTrue(service.getIdempotencyRecord(c2.consentId(), "idem-c-1", tpp1C2).isEmpty());
        EnforceConsentScopeUseCase.EnforcedScopeResult betaFresh = service.enforceScope(
                c1.consentId(), "accounts", tpp2C1, "ix-beta", 1L, VALID_TRACEPARENT, "idem-c-1");
        assertFalse(betaFresh.idempotentReplay());

        // 4. In-progress reservation conflict fails closed with retryable IDEMPOTENCY_IN_PROGRESS
        String fp = ConsentScopeIdempotencyRecord.computePayloadFingerprint(
                "ENFORCE_SCOPE", c1.consentId(), "balances", null, 1L);
        ConsentScopeIdempotencyPort.ReserveResult held = idempotencyAdapter.tryReserve("tpp-alpha", "idem-inflight", fp, BASE_TIME);
        assertEquals(ConsentScopeIdempotencyPort.ReserveStatus.RESERVED, held.status());
        ConsentScopeIdempotencyConflictException inProgressEx = assertThrows(ConsentScopeIdempotencyConflictException.class, () ->
                service.enforceScope(c1.consentId(), "balances", tpp1C1, "ix-inflight", 1L, VALID_TRACEPARENT, "idem-inflight"));
        assertEquals("IDEMPOTENCY_IN_PROGRESS", inProgressEx.reasonCode());
        assertTrue(inProgressEx.retryable());
        assertEquals(ConsentEnforcementFailureCategory.CONCURRENCY_CONFLICT, inProgressEx.failureCategory());
        // Different payload while in-flight -> PAYLOAD_CONFLICT
        ConsentScopeIdempotencyConflictException inProgressDiffEx = assertThrows(ConsentScopeIdempotencyConflictException.class, () ->
                service.enforceScope(c1.consentId(), "accounts", tpp1C1, "ix-inflight-diff", 1L, VALID_TRACEPARENT, "idem-inflight"));
        assertEquals("IDEMPOTENCY_PAYLOAD_CONFLICT", inProgressDiffEx.reasonCode());
        idempotencyAdapter.releaseReservation("tpp-alpha", "idem-inflight", held.reservationToken());

        // 4b. Balance and revocation blank-input / payload-conflict / in-progress / invalid-lookup edge cases
        assertEquals("INVALID_SCOPE_REQUEST", assertThrows(ConsentScopeEnforcementException.class, () ->
                service.enforceAndReadBalances(c1.consentId(), "  ", tpp1C1, "ix-bal-blank", 1L, VALID_TRACEPARENT, "idem-bal-blank")).reasonCode());
        assertEquals("IDEMPOTENCY_PAYLOAD_CONFLICT", assertThrows(ConsentScopeIdempotencyConflictException.class, () ->
                service.enforceAndReadBalances(c1.consentId(), "OPF-ACC-001", tpp1C1, "ix-bal-conf", 1L, VALID_TRACEPARENT, "idem-c-1")).reasonCode());
        String balFp = ConsentScopeIdempotencyRecord.computePayloadFingerprint(
                "ENFORCE_BALANCES", c1.consentId(), "balances", "OPF-ACC-001", 1L);
        ConsentScopeIdempotencyPort.ReserveResult heldBal = idempotencyAdapter.tryReserve("tpp-alpha", "idem-bal-inflight", balFp, BASE_TIME);
        assertEquals("IDEMPOTENCY_IN_PROGRESS", assertThrows(ConsentScopeIdempotencyConflictException.class, () ->
                service.enforceAndReadBalances(c1.consentId(), "OPF-ACC-001", tpp1C1, "ix-bal-ip", 1L, VALID_TRACEPARENT, "idem-bal-inflight")).reasonCode());
        idempotencyAdapter.releaseReservation("tpp-alpha", "idem-bal-inflight", heldBal.reservationToken());

        String revFp = ConsentScopeIdempotencyRecord.computePayloadFingerprint(
                "REVOKE_CONSENT", c1.consentId(), "revoke", null, 1L);
        ConsentScopeIdempotencyPort.ReserveResult heldRev = idempotencyAdapter.tryReserve("tpp-alpha", "idem-rev-inflight", revFp, BASE_TIME);
        assertEquals("IDEMPOTENCY_IN_PROGRESS", assertThrows(ConsentScopeIdempotencyConflictException.class, () ->
                service.revokeConsent(c1.consentId(), 1L, tpp1C1, "ix-rev-ip", VALID_TRACEPARENT, "idem-rev-inflight")).reasonCode());
        idempotencyAdapter.releaseReservation("tpp-alpha", "idem-rev-inflight", heldRev.reservationToken());

        assertEquals("INVALID_IDEMPOTENCY_KEY", assertThrows(ConsentScopeEnforcementException.class, () ->
                service.getIdempotencyRecord(c1.consentId(), "bad key!", tpp1C1)).reasonCode());

        // 5. requireIdempotencyKeyForRevocation=true rejects revocation without key (and 503 if kill switch off)
        ConsentScopeEnforcementService strictRevokeService = new ConsentScopeEnforcementService(
                consentRepository, new InMemoryAispDataAdapter(), auditAdapter, observabilityAdapter, idempotencyAdapter,
                Clock.fixed(BASE_TIME, ZoneOffset.UTC), true, 50, 0.50d, 4, true, Duration.ofMinutes(30), true);
        ConsentScopeEnforcementException missingRevokeKey = assertThrows(ConsentScopeEnforcementException.class, () ->
                strictRevokeService.revokeConsent(c2.consentId(), 1L, tpp1C2, "ix-no-key", VALID_TRACEPARENT, null));
        assertEquals("IDEMPOTENCY_KEY_REQUIRED", missingRevokeKey.reasonCode());

        ConsentScopeEnforcementService strictDisabledService = new ConsentScopeEnforcementService(
                consentRepository, new InMemoryAispDataAdapter(), auditAdapter, observabilityAdapter, idempotencyAdapter,
                Clock.fixed(BASE_TIME, ZoneOffset.UTC), true, 50, 0.50d, 4, false, Duration.ofMinutes(30), true);
        assertThrows(ConsentIdempotencyDisabledException.class, () ->
                strictDisabledService.revokeConsent(c2.consentId(), 1L, tpp1C2, "ix-no-key-dis", VALID_TRACEPARENT, null));

        // 6. Kill switch disabled: calls without key succeed; calls with key or lookup fail closed 503
        ConsentScopeEnforcementService disabledService = new ConsentScopeEnforcementService(
                consentRepository, new InMemoryAispDataAdapter(), auditAdapter, observabilityAdapter, idempotencyAdapter,
                Clock.fixed(BASE_TIME, ZoneOffset.UTC), true, 50, 0.50d, 4, false, Duration.ofMinutes(30), false);
        assertEquals(ConsentScopeEnforcementDecision.Outcome.GRANTED,
                disabledService.enforceScope(c2.consentId(), "balances", tpp1C2, "ix-no-idem-ks").decision().outcome());
        assertThrows(ConsentIdempotencyDisabledException.class, () ->
                disabledService.enforceScope(c2.consentId(), "balances", tpp1C2, "ix-ks-scope", 1L, VALID_TRACEPARENT, "idem-ks-1"));
        assertThrows(ConsentIdempotencyDisabledException.class, () ->
                disabledService.enforceAndReadBalances(c2.consentId(), "OPF-ACC-001", tpp1C2, "ix-ks-bal", 1L, VALID_TRACEPARENT, "idem-ks-2"));
        assertThrows(ConsentIdempotencyDisabledException.class, () ->
                disabledService.revokeConsent(c2.consentId(), 1L, tpp1C2, "ix-ks-rev", VALID_TRACEPARENT, "idem-ks-3"));
        assertThrows(ConsentIdempotencyDisabledException.class, () ->
                disabledService.getIdempotencyRecord(c2.consentId(), "idem-c-1", tpp1C2));

        // 7. Invalid constructor TTL fails fast
        assertThrows(IllegalArgumentException.class, () -> new ConsentScopeEnforcementService(
                consentRepository, new InMemoryAispDataAdapter(), auditAdapter, observabilityAdapter, idempotencyAdapter,
                Clock.fixed(BASE_TIME, ZoneOffset.UTC), true, 50, 0.50d, 4, true, Duration.ZERO, false));
        assertThrows(IllegalArgumentException.class, () -> new ConsentScopeEnforcementService(
                consentRepository, new InMemoryAispDataAdapter(), auditAdapter, observabilityAdapter, idempotencyAdapter,
                Clock.fixed(BASE_TIME, ZoneOffset.UTC), true, 50, 0.50d, 4, true, Duration.ofSeconds(-5), false));
    }

    @Test
    void enforcesBoundedLruCapacityTtlExpiryConcurrentRetriesIoBudgetAndTwelveFactorConfig() throws Exception {
        Consent consent = consentService.authorizeConsent(
                consentService.createConsent("accounts balances", Duration.ofHours(2)).consentId());
        ConsentTokenContext token = ConsentTokenContext.authenticated(
                "tpp-io-149", Set.of("accounts", "balances"), consent.consentId(), BASE_TIME.plus(Duration.ofHours(3)), true);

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
        InMemoryConsentScopeIdempotencyAdapter boundedAdapter = new InMemoryConsentScopeIdempotencyAdapter(16);
        ConsentScopeEnforcementService boundedService = new ConsentScopeEnforcementService(
                countingRepo,
                new InMemoryAispDataAdapter(),
                new InMemoryConsentScopeAuditAdapter(),
                new InMemoryConsentScopeObservabilityAdapter(),
                boundedAdapter,
                Clock.fixed(BASE_TIME, ZoneOffset.UTC),
                true,
                20,
                0.90d,
                4,
                true,
                Duration.ofSeconds(120),
                false
        );

        long startNanos = System.nanoTime();
        for (int i = 0; i < 40; i++) {
            boundedService.enforceScope(
                    consent.consentId(), "balances", token, "ix-lru-" + i, 1L, VALID_TRACEPARENT, "idem-lru-" + i);
        }
        assertEquals(16, boundedAdapter.size());
        // Oldest key evicted; newest key still present
        assertTrue(boundedAdapter.find("tpp-io-149", "idem-lru-0", BASE_TIME).isEmpty());
        assertTrue(boundedAdapter.find("tpp-io-149", "idem-lru-39", BASE_TIME).isPresent());

        // 24 concurrent identical revocation retries execute CAS exactly once
        int threads = 24;
        CountDownLatch gate = new CountDownLatch(1);
        List<Future<EnforceConsentScopeUseCase.RevocationResult>> futures = new ArrayList<>();
        try (ExecutorService pool = Executors.newVirtualThreadPerTaskExecutor()) {
            for (int i = 0; i < threads; i++) {
                final String ix = "ix-conc-rev-" + i;
                futures.add(pool.submit(() -> {
                    gate.await();
                    return boundedService.revokeConsent(
                            consent.consentId(), 1L, token, ix, VALID_TRACEPARENT, "idem-conc-rev-1");
                }));
            }
            gate.countDown();
            int fresh = 0;
            int replayed = 0;
            for (Future<EnforceConsentScopeUseCase.RevocationResult> f : futures) {
                EnforceConsentScopeUseCase.RevocationResult r = f.get();
                assertEquals(ConsentStatus.REVOKED, r.status());
                assertEquals(2L, r.consentVersion());
                if (r.idempotentReplay()) {
                    replayed++;
                } else {
                    fresh++;
                }
            }
            assertEquals(1, fresh);
            assertEquals(threads - 1, replayed);
        }
        long elapsedMs = (System.nanoTime() - startNanos) / 1_000_000L;
        assertTrue(boundedAdapter.size() <= 16);
        assertTrue(repoReads.get() <= 40 + threads, "Expected <= 1 repo read/req, got " + repoReads.get());
        assertTrue(elapsedMs <= 500L, "Burst exceeded 500 ms budget: " + elapsedMs + " ms");

        // Static zero-filesystem-scan verification
        for (String rel : List.of(
                "src/main/java/com/xbank/opf/party/application/service/ConsentScopeEnforcementService.java",
                "src/main/java/com/xbank/opf/party/infrastructure/adapter/in/web/ConsentScopeEnforcementController.java",
                "src/main/java/com/xbank/opf/party/infrastructure/adapter/out/persistence/InMemoryConsentScopeIdempotencyAdapter.java"
        )) {
            String src = Files.readString(Path.of(rel), StandardCharsets.UTF_8);
            assertFalse(src.contains("Files.walk"));
            assertFalse(src.contains("Files.list"));
            assertFalse(src.contains("java.io.File"));
        }

        // Twelve-Factor config validation for opf.consent-idempotency.*
        new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(ValidationAutoConfiguration.class))
                .withUserConfiguration(PropsConfig.class)
                .withPropertyValues(
                        "opf.consent-idempotency.max-entries=0",
                        "opf.consent-idempotency.ttl-seconds=0"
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
                        "opf.consent-idempotency.enabled=true",
                        "opf.consent-idempotency.max-entries=512",
                        "opf.consent-idempotency.ttl-seconds=7200",
                        "opf.consent-idempotency.require-key-for-revocation=true"
                )
                .run(ctx -> {
                    assertNull(ctx.getStartupFailure());
                    PartyModuleProperties props = ctx.getBean(PartyModuleProperties.class);
                    assertTrue(props.getConsentIdempotency().isEnabled());
                    assertEquals(512, props.getConsentIdempotency().getMaxEntries());
                    assertEquals(7200L, props.getConsentIdempotency().getTtlSeconds());
                    assertTrue(props.getConsentIdempotency().isRequireKeyForRevocation());

                    PartyCapacityConfig capacityConfig = new PartyCapacityConfig();
                    ConsentScopeIdempotencyPort port = capacityConfig.consentScopeIdempotencyPort(props);
                    EnforceConsentScopeUseCase wired = capacityConfig.enforceConsentScopeUseCase(
                            consentRepository,
                            new InMemoryAispDataAdapter(),
                            auditAdapter,
                            new InMemoryConsentScopeObservabilityAdapter(),
                            port,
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
