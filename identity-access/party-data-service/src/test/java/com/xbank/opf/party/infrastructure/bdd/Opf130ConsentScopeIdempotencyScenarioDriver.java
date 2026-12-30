package com.xbank.opf.party.infrastructure.bdd;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.xbank.opf.party.application.port.in.EnforceConsentScopeUseCase;
import com.xbank.opf.party.application.service.ConsentManagementService;
import com.xbank.opf.party.application.service.ConsentScopeEnforcementService;
import com.xbank.opf.party.domain.model.Consent;
import com.xbank.opf.party.domain.model.ConsentScopeAuditEntry;
import com.xbank.opf.party.domain.model.ConsentScopeEnforcementDecision;
import com.xbank.opf.party.domain.model.ConsentScopeEnforcementException;
import com.xbank.opf.party.domain.model.ConsentStatus;
import com.xbank.opf.party.domain.model.ConsentTokenContext;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryAispDataAdapter;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryConsentRepository;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryConsentScopeAuditAdapter;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryConsentScopeIdempotencyAdapter;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Set;

/**
 * Executable BDD scenario driver for {@code opf/opf_consent_scope_enforcement_followup_1.feature} (OPF-130).
 */
final class Opf130ConsentScopeIdempotencyScenarioDriver {

    private static final String CLIENT_ID = "tpp-bdd-130";
    private static final String HAPPY_REQUEST_ID = "idem-bdd-130-1";
    private static final String DENY_REQUEST_ID = "idem-bdd-130-2";

    private InMemoryConsentRepository consentRepository;
    private ConsentManagementService consentService;
    private InMemoryConsentScopeAuditAdapter auditAdapter;
    private InMemoryConsentScopeIdempotencyAdapter idempotencyAdapter;
    private ConsentScopeEnforcementService enforcementService;
    private Consent activeConsent;
    private EnforceConsentScopeUseCase.IdempotentScopeResult firstResult;
    private EnforceConsentScopeUseCase.IdempotentScopeResult replayedResult;
    private ConsentScopeEnforcementException deniedException;

    void prepareHappyScenario() {
        consentRepository = new InMemoryConsentRepository();
        consentService = new ConsentManagementService(consentRepository, 60L);
        auditAdapter = new InMemoryConsentScopeAuditAdapter();
        idempotencyAdapter = new InMemoryConsentScopeIdempotencyAdapter();
        enforcementService = new ConsentScopeEnforcementService(
                consentRepository,
                new InMemoryAispDataAdapter(),
                auditAdapter,
                idempotencyAdapter,
                Clock.systemUTC()
        );
        activeConsent = consentService.createConsent("accounts balances", Duration.ofMinutes(30));
        consentService.authorizeConsent(activeConsent.consentId());
        firstResult = null;
        replayedResult = null;
        deniedException = null;
    }

    void processValidDomainRequest() {
        ConsentTokenContext token = ConsentTokenContext.authenticated(
                CLIENT_ID,
                Set.of("openfinance:accounts.read", "balances"),
                activeConsent.consentId(),
                Instant.now().plusSeconds(600),
                true
        );
        firstResult = enforcementService.enforceScopeIdempotent(
                activeConsent.consentId(),
                "balances",
                token,
                "corr-bdd-130-happy-1",
                HAPPY_REQUEST_ID
        );
        replayedResult = enforcementService.enforceScopeIdempotent(
                activeConsent.consentId(),
                " BALANCES ",
                token,
                "corr-bdd-130-happy-retry",
                HAPPY_REQUEST_ID
        );
    }

    void assertHappyOutcomeAudited() {
        assertNotNull(firstResult);
        assertNotNull(replayedResult);
        assertEquals(ConsentScopeEnforcementDecision.Outcome.GRANTED, firstResult.decision().outcome());
        assertFalse(firstResult.idempotentReplay());
        assertTrue(replayedResult.idempotentReplay());
        assertEquals(firstResult.decisionId(), replayedResult.decisionId());
        assertEquals(firstResult.originalAuditId(), replayedResult.originalAuditId());
        assertEquals(firstResult.payloadFingerprint(), replayedResult.payloadFingerprint());
        assertEquals(firstResult.decision(), replayedResult.decision());
        assertNotEquals(firstResult.auditEntry().auditId(), replayedResult.auditEntry().auditId());
        assertTrue(idempotencyAdapter.findByClientAndKey(CLIENT_ID, HAPPY_REQUEST_ID).isPresent());
        assertTrue(enforcementService.verifyAuditIntegrity());

        List<ConsentScopeAuditEntry> trail = enforcementService.getAuditTrail(activeConsent.consentId());
        assertEquals(2, trail.size());
        assertEquals(ConsentScopeEnforcementDecision.Outcome.GRANTED, trail.get(0).outcome());
        assertEquals(ConsentScopeEnforcementDecision.Outcome.IDEMPOTENT_REPLAY, trail.get(1).outcome());
        assertEquals(trail.get(0).entryHash(), trail.get(1).previousHash());
    }

    void prepareOutOfPolicyScenario() {
        consentRepository = new InMemoryConsentRepository();
        consentService = new ConsentManagementService(consentRepository, 60L);
        auditAdapter = new InMemoryConsentScopeAuditAdapter();
        idempotencyAdapter = new InMemoryConsentScopeIdempotencyAdapter();
        enforcementService = new ConsentScopeEnforcementService(
                consentRepository,
                new InMemoryAispDataAdapter(),
                auditAdapter,
                idempotencyAdapter,
                Clock.systemUTC()
        );
        activeConsent = consentService.createConsent("accounts", Duration.ofMinutes(30));
        consentService.authorizeConsent(activeConsent.consentId());
        deniedException = null;
    }

    void validateOutOfPolicyRequest() {
        ConsentTokenContext token = ConsentTokenContext.authenticated(
                CLIENT_ID,
                Set.of("openfinance:accounts.read", "balances"),
                activeConsent.consentId(),
                Instant.now().plusSeconds(600),
                true
        );
        try {
            enforcementService.enforceScopeIdempotent(
                    activeConsent.consentId(),
                    "balances",
                    token,
                    "corr-bdd-130-deny",
                    DENY_REQUEST_ID
            );
        } catch (ConsentScopeEnforcementException ex) {
            deniedException = ex;
        }
    }

    void assertDeniedFailClosedWithZeroCorruption() {
        assertNotNull(deniedException, "Out-of-scope idempotent request must fail closed");
        assertEquals("CONSENT_SCOPE_INSUFFICIENT", deniedException.reasonCode());
        assertFalse(deniedException.isConflict());
        assertNotNull(deniedException.auditId());
        assertEquals(64, deniedException.entryHash().length());
        assertEquals(ConsentStatus.AUTHORISED, consentRepository.findById(activeConsent.consentId()).orElseThrow().status());
        assertTrue(idempotencyAdapter.findByClientAndKey(CLIENT_ID, DENY_REQUEST_ID).isEmpty());
        assertTrue(enforcementService.verifyAuditIntegrity());

        List<ConsentScopeAuditEntry> trail = enforcementService.getAuditTrail(activeConsent.consentId());
        assertEquals(1, trail.size());
        assertEquals(ConsentScopeEnforcementDecision.Outcome.DENIED, trail.get(0).outcome());
        assertEquals(deniedException.entryHash(), trail.get(0).entryHash());
    }
}
