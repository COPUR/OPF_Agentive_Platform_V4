package com.xbank.opf.party.application.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.xbank.opf.party.domain.model.Consent;
import com.xbank.opf.party.domain.model.ConsentScopeAuditRecord;
import com.xbank.opf.party.domain.model.ConsentScopeEnforcementDecision;
import com.xbank.opf.party.domain.model.ConsentScopeEnforcementException;
import com.xbank.opf.party.domain.model.ConsentStatus;
import com.xbank.opf.party.domain.model.ConsentTokenContext;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryAispDataAdapter;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryConsentRepository;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryConsentScopeAuditAdapter;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class ConsentScopeEnforcementServiceTest {

    private MutableClock clock;
    private InMemoryConsentRepository consentRepository;
    private ConsentManagementService consentService;
    private InMemoryAispDataAdapter aispRepository;
    private InMemoryConsentScopeAuditAdapter auditAdapter;
    private ConsentScopeEnforcementService enforcementService;

    @BeforeEach
    void setUp() {
        clock = new MutableClock(Instant.parse("2026-12-29T10:00:00Z"));
        consentRepository = new InMemoryConsentRepository();
        consentService = new ConsentManagementService(consentRepository, clock, Duration.ofHours(1));
        aispRepository = new InMemoryAispDataAdapter();
        auditAdapter = new InMemoryConsentScopeAuditAdapter();
        enforcementService = new ConsentScopeEnforcementService(
                consentRepository,
                aispRepository,
                auditAdapter,
                clock
        );
    }

    @Test
    void grantsBalanceReadWithinConsentScopeAndValidityWindowAndRecordsAudit() {
        Consent consent = consentService.createConsent("accounts balances", Duration.ofMinutes(30));
        consentService.authorizeConsent(consent.consentId());

        ConsentTokenContext token = ConsentTokenContext.authenticated(
                "tpp-client-01",
                Set.of("openfinance:accounts.read", "balances"),
                consent.consentId(),
                clock.instant().plusSeconds(600),
                true
        );

        var result = enforcementService.enforceAndReadBalances(
                consent.consentId(),
                "OPF-ACC-001",
                token,
                "fapi-ix-001"
        );

        assertNotNull(result.auditId());
        assertEquals(ConsentScopeEnforcementDecision.Outcome.GRANTED, result.decision().outcome());
        assertEquals("GRANTED", result.decision().reasonCode());
        assertFalse(result.balances().isEmpty());

        List<ConsentScopeAuditRecord> audits = auditAdapter.findByConsentId(consent.consentId());
        assertEquals(1, audits.size());
        assertEquals(ConsentScopeEnforcementDecision.Outcome.GRANTED, audits.get(0).outcome());
        assertEquals("tpp-client-01", audits.get(0).clientId());
        assertEquals("fapi-ix-001", audits.get(0).interactionId());
        assertEquals("balances", audits.get(0).requestedScope());
    }

    @Test
    void rejectsRequestExceedingGrantedConsentScopeFailClosedAndRecordsAudit() {
        Consent consent = consentService.createConsent("accounts", Duration.ofMinutes(30));
        consentService.authorizeConsent(consent.consentId());

        ConsentTokenContext token = ConsentTokenContext.authenticated(
                "tpp-client-01",
                Set.of("openfinance:accounts.read", "balances"),
                consent.consentId(),
                clock.instant().plusSeconds(600),
                true
        );

        ConsentScopeEnforcementException ex = assertThrows(
                ConsentScopeEnforcementException.class,
                () -> enforcementService.enforceAndReadBalances(consent.consentId(), "OPF-ACC-001", token, "fapi-ix-002")
        );

        assertEquals("CONSENT_SCOPE_INSUFFICIENT", ex.reasonCode());
        assertNotNull(ex.auditId());
        assertEquals(ConsentStatus.AUTHORISED, consentRepository.findById(consent.consentId()).orElseThrow().status());

        List<ConsentScopeAuditRecord> audits = auditAdapter.findByConsentId(consent.consentId());
        assertEquals(1, audits.size());
        assertEquals(ConsentScopeEnforcementDecision.Outcome.DENIED, audits.get(0).outcome());
        assertEquals("CONSENT_SCOPE_INSUFFICIENT", audits.get(0).reasonCode());
    }

    @Test
    void rejectsExpiredConsentFailClosedAndRecordsAuditWithoutCorruptingData() {
        Consent consent = consentService.createConsent("accounts balances", Duration.ofMinutes(5));
        consentService.authorizeConsent(consent.consentId());
        clock.advance(Duration.ofMinutes(10));

        ConsentTokenContext token = ConsentTokenContext.authenticated(
                "tpp-client-01",
                Set.of("openfinance:accounts.read", "balances"),
                consent.consentId(),
                clock.instant().plusSeconds(600),
                true
        );

        ConsentScopeEnforcementException ex = assertThrows(
                ConsentScopeEnforcementException.class,
                () -> enforcementService.enforceAndReadBalances(consent.consentId(), "OPF-ACC-001", token, "fapi-ix-003")
        );

        assertEquals("CONSENT_EXPIRED", ex.reasonCode());
        assertEquals(ConsentStatus.EXPIRED, consentRepository.findById(consent.consentId()).orElseThrow().status());
        List<ConsentScopeAuditRecord> audits = auditAdapter.findByConsentId(consent.consentId());
        assertEquals(1, audits.size());
        assertEquals("CONSENT_EXPIRED", audits.get(0).reasonCode());
    }

    @Test
    void rejectsRevokedAndAwaitingConsentFailClosedAndAudits() {
        Consent awaiting = consentService.createConsent("accounts balances", Duration.ofMinutes(30));
        ConsentTokenContext awaitingToken = ConsentTokenContext.authenticated(
                "tpp-client-01", Set.of("openfinance:accounts.read"), awaiting.consentId(),
                clock.instant().plusSeconds(600), true);

        ConsentScopeEnforcementException exAwaiting = assertThrows(
                ConsentScopeEnforcementException.class,
                () -> enforcementService.enforceScope(awaiting.consentId(), "balances", awaitingToken, "fapi-ix-004")
        );
        assertEquals("CONSENT_NOT_AUTHORISED", exAwaiting.reasonCode());

        consentService.authorizeConsent(awaiting.consentId());
        consentService.revokeConsent(awaiting.consentId());

        ConsentScopeEnforcementException exRevoked = assertThrows(
                ConsentScopeEnforcementException.class,
                () -> enforcementService.enforceScope(awaiting.consentId(), "balances", awaitingToken, "fapi-ix-005")
        );
        assertEquals("CONSENT_REVOKED", exRevoked.reasonCode());
        assertEquals(2, auditAdapter.findByConsentId(awaiting.consentId()).size());
    }

    @Test
    void failsClosedOnMissingExpiredUnboundMismatchedOrUnscopedTokensAndMalformedRequests() {
        Consent consent = consentService.createConsent("accounts balances", Duration.ofMinutes(30));
        consentService.authorizeConsent(consent.consentId());

        // Missing/unauthenticated token
        ConsentScopeEnforcementException exMissing = assertThrows(
                ConsentScopeEnforcementException.class,
                () -> enforcementService.enforceScope(consent.consentId(), "balances", ConsentTokenContext.unauthenticated(), "ix-t1")
        );
        assertEquals("TOKEN_MISSING_OR_INVALID", exMissing.reasonCode());

        // Unbound client token (no mTLS / DPoP cnf binding)
        ConsentTokenContext unbound = ConsentTokenContext.authenticated(
                "tpp-client-01", Set.of("openfinance:accounts.read"), consent.consentId(),
                clock.instant().plusSeconds(300), false);
        ConsentScopeEnforcementException exUnbound = assertThrows(
                ConsentScopeEnforcementException.class,
                () -> enforcementService.enforceScope(consent.consentId(), "balances", unbound, "ix-t2")
        );
        assertEquals("TOKEN_CLIENT_UNBOUND", exUnbound.reasonCode());

        // Expired token
        ConsentTokenContext expired = ConsentTokenContext.authenticated(
                "tpp-client-01", Set.of("openfinance:accounts.read"), consent.consentId(),
                clock.instant().minusSeconds(10), true);
        ConsentScopeEnforcementException exExpired = assertThrows(
                ConsentScopeEnforcementException.class,
                () -> enforcementService.enforceScope(consent.consentId(), "balances", expired, "ix-t3")
        );
        assertEquals("TOKEN_EXPIRED", exExpired.reasonCode());

        // Cross-consent token mismatch
        ConsentTokenContext mismatched = ConsentTokenContext.authenticated(
                "tpp-client-01", Set.of("openfinance:accounts.read"), "c-other-consent",
                clock.instant().plusSeconds(300), true);
        ConsentScopeEnforcementException exMismatch = assertThrows(
                ConsentScopeEnforcementException.class,
                () -> enforcementService.enforceScope(consent.consentId(), "balances", mismatched, "ix-t4")
        );
        assertEquals("TOKEN_CONSENT_MISMATCH", exMismatch.reasonCode());

        // Insufficient token scope
        ConsentTokenContext wrongScope = ConsentTokenContext.authenticated(
                "tpp-client-01", Set.of("openfinance:webhooks"), consent.consentId(),
                clock.instant().plusSeconds(300), true);
        ConsentScopeEnforcementException exTokenScope = assertThrows(
                ConsentScopeEnforcementException.class,
                () -> enforcementService.enforceScope(consent.consentId(), "balances", wrongScope, "ix-t5")
        );
        assertEquals("TOKEN_SCOPE_INSUFFICIENT", exTokenScope.reasonCode());

        // Malformed blank consent id or unknown scope
        ConsentTokenContext valid = ConsentTokenContext.authenticated(
                "tpp-client-01", Set.of("openfinance:accounts.read"), null,
                clock.instant().plusSeconds(300), true);
        ConsentScopeEnforcementException exBlank = assertThrows(
                ConsentScopeEnforcementException.class,
                () -> enforcementService.enforceScope("   ", "balances", valid, "ix-t6")
        );
        assertEquals("MALFORMED_REQUEST", exBlank.reasonCode());

        ConsentScopeEnforcementException exNotFound = assertThrows(
                ConsentScopeEnforcementException.class,
                () -> enforcementService.enforceScope("c-nonexistent", "balances", valid, "ix-t7")
        );
        assertEquals("CONSENT_NOT_FOUND", exNotFound.reasonCode());
        assertTrue(auditAdapter.findAll().size() >= 7);
    }

    private static final class MutableClock extends Clock {
        private Instant current;

        private MutableClock(Instant initial) {
            this.current = initial;
        }

        void advance(Duration delta) {
            this.current = this.current.plus(delta);
        }

        @Override
        public ZoneOffset getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(java.time.ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return current;
        }
    }
}
