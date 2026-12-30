package com.xbank.opf.party.application.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.xbank.opf.party.application.port.in.EnforceConsentScopeUseCase;
import com.xbank.opf.party.domain.model.AispAccountNotFoundException;
import com.xbank.opf.party.domain.model.Consent;
import com.xbank.opf.party.domain.model.ConsentScopeAuditEntry;
import com.xbank.opf.party.domain.model.ConsentScopeEnforcementDecision;
import com.xbank.opf.party.domain.model.ConsentScopeEnforcementException;
import com.xbank.opf.party.domain.model.ConsentTokenContext;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryAispDataAdapter;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryConsentRepository;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryConsentScopeAuditAdapter;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class ConsentScopeEnforcementServiceTest {

    private static final Instant BASE_TIME = Instant.parse("2026-12-30T12:00:00Z");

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
    void grantsWithinScopeAndLinksHashChainedAuditTrailAcrossTransitions() {
        Consent consent = consentService.createConsent("accounts balances", Duration.ofHours(1));
        consentService.authorizeConsent(consent.consentId());

        ConsentTokenContext token = ConsentTokenContext.authenticated(
                "tpp-aisp-01",
                Set.of("openfinance:accounts.read", "balances"),
                consent.consentId(),
                BASE_TIME.plusSeconds(600),
                true
        );

        EnforceConsentScopeUseCase.EnforcedScopeResult first = service.enforceScope(
                consent.consentId(), "balances", token, "ix-134-1");
        assertEquals(ConsentScopeEnforcementDecision.Outcome.GRANTED, first.decision().outcome());
        assertEquals(1L, first.auditEntry().sequence());
        assertEquals(ConsentScopeAuditEntry.GENESIS_HASH, first.auditEntry().previousHash());
        assertTrue(first.auditEntry().verifyIntegrity(ConsentScopeAuditEntry.GENESIS_HASH));

        EnforceConsentScopeUseCase.EnforcedBalanceResult second = service.enforceAndReadBalances(
                consent.consentId(), "OPF-ACC-001", token, "ix-134-2");
        assertEquals(ConsentScopeEnforcementDecision.Outcome.GRANTED, second.decision().outcome());
        assertFalse(second.balances().isEmpty());
        assertEquals(2L, second.auditEntry().sequence());
        assertEquals(first.auditEntry().entryHash(), second.auditEntry().previousHash());
        assertNotEquals(first.auditEntry().entryHash(), second.auditEntry().entryHash());
        assertTrue(service.verifyAuditIntegrity());

        List<ConsentScopeAuditEntry> trail = service.getAuditTrail(consent.consentId());
        assertEquals(2, trail.size());
        assertEquals(2, auditAdapter.findAll().size());

        // Missing account throws AispAccountNotFoundException after scope check succeeds
        assertThrows(AispAccountNotFoundException.class, () ->
                service.enforceAndReadBalances(consent.consentId(), "OPF-ACC-UNKNOWN", token, "ix-134-404"));
        assertTrue(service.verifyAuditIntegrity());
    }

    @Test
    void enforcesFailClosedOnAllTokenConsentAndScopeViolationsAndDetectsTampering() {
        Consent consent = consentService.createConsent("accounts", Duration.ofMinutes(15));
        consentService.authorizeConsent(consent.consentId());

        // 1. Null / unauthenticated token
        ConsentScopeEnforcementException unauth = assertThrows(ConsentScopeEnforcementException.class, () ->
                service.enforceScope(consent.consentId(), "accounts", null, "ix-unauth"));
        assertEquals("TOKEN_UNAUTHENTICATED", unauth.reasonCode());

        ConsentScopeEnforcementException unauth2 = assertThrows(ConsentScopeEnforcementException.class, () ->
                service.enforceScope(consent.consentId(), "accounts", ConsentTokenContext.unauthenticated(), "ix-unauth2"));
        assertEquals("TOKEN_UNAUTHENTICATED", unauth2.reasonCode());

        // 2. Unbound token (no mTLS/DPoP cnf)
        ConsentTokenContext unbound = ConsentTokenContext.authenticated(
                "tpp-1", Set.of("accounts"), consent.consentId(), BASE_TIME.plusSeconds(600), false);
        assertEquals("TOKEN_NOT_CLIENT_BOUND", assertThrows(ConsentScopeEnforcementException.class, () ->
                service.enforceScope(consent.consentId(), "accounts", unbound, "ix-unbound")).reasonCode());

        // 3. Expired token (and null expiresAt treated as expired fail-closed)
        ConsentTokenContext expiredTok = ConsentTokenContext.authenticated(
                "tpp-1", Set.of("accounts"), consent.consentId(), BASE_TIME.minusSeconds(1), true);
        assertEquals("TOKEN_EXPIRED", assertThrows(ConsentScopeEnforcementException.class, () ->
                service.enforceScope(consent.consentId(), "accounts", expiredTok, "ix-exp-tok")).reasonCode());
        ConsentTokenContext nullExpTok = ConsentTokenContext.authenticated(
                "tpp-1", Set.of("accounts"), consent.consentId(), null, true);
        assertTrue(nullExpTok.isExpiredAt(BASE_TIME));

        // 4. Missing/blank consentId or requestedScope or invalid scope token
        ConsentTokenContext validToken = ConsentTokenContext.authenticated(
                "tpp-1", Set.of("openfinance:accounts.read", "accounts", "balances"), consent.consentId(), BASE_TIME.plusSeconds(600), true);
        assertEquals("INVALID_SCOPE_REQUEST", assertThrows(ConsentScopeEnforcementException.class, () ->
                service.enforceScope(" ", "accounts", validToken, "ix-blank-cid")).reasonCode());
        assertEquals("INVALID_SCOPE_REQUEST", assertThrows(ConsentScopeEnforcementException.class, () ->
                service.enforceScope(consent.consentId(), " ", validToken, "ix-blank-sc")).reasonCode());
        assertEquals("INVALID_SCOPE_REQUEST", assertThrows(ConsentScopeEnforcementException.class, () ->
                service.enforceScope(consent.consentId(), "unknown_invalid_scope", validToken, "ix-bad-sc")).reasonCode());

        // 5. Token consent_id mismatch
        ConsentTokenContext wrongConsentTok = ConsentTokenContext.authenticated(
                "tpp-1", Set.of("accounts"), "c-other", BASE_TIME.plusSeconds(600), true);
        assertEquals("TOKEN_CONSENT_MISMATCH", assertThrows(ConsentScopeEnforcementException.class, () ->
                service.enforceScope(consent.consentId(), "accounts", wrongConsentTok, "ix-mismatch")).reasonCode());

        // 6. Consent not found
        ConsentTokenContext missingTok = ConsentTokenContext.authenticated(
                "tpp-1", Set.of("accounts"), "c-does-not-exist", BASE_TIME.plusSeconds(600), true);
        assertEquals("CONSENT_NOT_FOUND", assertThrows(ConsentScopeEnforcementException.class, () ->
                service.enforceScope("c-does-not-exist", "accounts", missingTok, "ix-nf")).reasonCode());

        // 7. Consent awaiting authorisation
        Consent awaiting = consentService.createConsent("accounts", Duration.ofHours(1));
        ConsentTokenContext awaitingTok = ConsentTokenContext.authenticated(
                "tpp-1", Set.of("accounts"), awaiting.consentId(), BASE_TIME.plusSeconds(600), true);
        assertEquals("CONSENT_NOT_AUTHORISED", assertThrows(ConsentScopeEnforcementException.class, () ->
                service.enforceScope(awaiting.consentId(), "accounts", awaitingTok, "ix-na")).reasonCode());

        // 8. Revoked consent
        Consent revoked = consentService.createConsent("accounts", Duration.ofHours(1));
        consentService.authorizeConsent(revoked.consentId());
        consentService.revokeConsent(revoked.consentId());
        ConsentTokenContext revTok = ConsentTokenContext.authenticated(
                "tpp-1", Set.of("accounts"), revoked.consentId(), BASE_TIME.plusSeconds(600), true);
        assertEquals("CONSENT_REVOKED", assertThrows(ConsentScopeEnforcementException.class, () ->
                service.enforceScope(revoked.consentId(), "accounts", revTok, "ix-rev")).reasonCode());

        // 9. Consent scope insufficient (consent only grants accounts, caller asks for balances)
        assertEquals("CONSENT_SCOPE_INSUFFICIENT", assertThrows(ConsentScopeEnforcementException.class, () ->
                service.enforceScope(consent.consentId(), "balances", validToken, "ix-cscope")).reasonCode());

        // 10. Token scope insufficient (consent grants accounts+balances, token only grants accounts)
        Consent fullConsent = consentService.createConsent("accounts balances", Duration.ofHours(1));
        consentService.authorizeConsent(fullConsent.consentId());
        ConsentTokenContext narrowTok = ConsentTokenContext.authenticated(
                "tpp-1", Set.of("accounts"), fullConsent.consentId(), BASE_TIME.plusSeconds(600), true);
        assertEquals("TOKEN_SCOPE_INSUFFICIENT", assertThrows(ConsentScopeEnforcementException.class, () ->
                service.enforceScope(fullConsent.consentId(), "balances", narrowTok, "ix-tscope")).reasonCode());

        // 11. Expired consent
        ConsentScopeEnforcementService laterService = new ConsentScopeEnforcementService(
                consentRepository,
                new InMemoryAispDataAdapter(),
                auditAdapter,
                Clock.fixed(BASE_TIME.plus(Duration.ofMinutes(20)), ZoneOffset.UTC)
        );
        ConsentTokenContext laterTok = ConsentTokenContext.authenticated(
                "tpp-1", Set.of("accounts"), consent.consentId(), BASE_TIME.plus(Duration.ofHours(1)), true);
        assertEquals("CONSENT_EXPIRED", assertThrows(ConsentScopeEnforcementException.class, () ->
                laterService.enforceScope(consent.consentId(), "accounts", laterTok, "ix-cexp")).reasonCode());

        // All recorded audit entries form an unbroken hash chain
        assertTrue(service.verifyAuditIntegrity());
        ConsentScopeAuditEntry first = auditAdapter.findAll().get(0);
        assertFalse(first.verifyIntegrity("deadbeef"));
        ConsentScopeAuditEntry tampered = new ConsentScopeAuditEntry(
                first.sequence(), first.auditId(), first.consentId(), first.clientId(), first.interactionId(),
                first.outcome(), "TAMPERED_REASON", first.requestedScope(), first.grantedScope(),
                first.previousHash(), first.entryHash(), first.recordedAt()
        );
        assertFalse(tampered.verifyIntegrity(ConsentScopeAuditEntry.GENESIS_HASH));
        assertThrows(IllegalStateException.class, () ->
                ConsentScopeAuditEntry.digestHex("probe", "NO_SUCH_DIGEST_ALGO"));
        assertFalse(narrowTok.hasScope(null));
    }

    @Test
    void preservesMonotonicTamperEvidentAuditChainUnderConcurrentEnforcements() throws Exception {
        Consent consent = consentService.createConsent("accounts balances", Duration.ofHours(1));
        consentService.authorizeConsent(consent.consentId());
        ConsentTokenContext token = ConsentTokenContext.authenticated(
                "tpp-conc", Set.of("accounts", "balances"), consent.consentId(), BASE_TIME.plusSeconds(600), true);

        int threads = 8;
        CountDownLatch gate = new CountDownLatch(1);
        try (ExecutorService pool = Executors.newFixedThreadPool(threads)) {
            List<Future<Long>> seqFutures = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                final String ix = "ix-conc-" + i;
                seqFutures.add(pool.submit(() -> {
                    gate.await();
                    return service.enforceScope(consent.consentId(), "balances", token, ix).auditEntry().sequence();
                }));
            }
            gate.countDown();
            List<Long> sequences = new ArrayList<>();
            for (Future<Long> f : seqFutures) {
                sequences.add(f.get());
            }
            assertEquals(threads, sequences.stream().distinct().count());
        }
        assertTrue(service.verifyAuditIntegrity());
        assertEquals(threads, service.getAuditTrail(consent.consentId()).size());
    }
}
