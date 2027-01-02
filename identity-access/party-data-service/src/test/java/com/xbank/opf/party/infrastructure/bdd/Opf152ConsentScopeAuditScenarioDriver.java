package com.xbank.opf.party.infrastructure.bdd;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.xbank.opf.party.application.port.in.EnforceConsentScopeUseCase;
import com.xbank.opf.party.application.service.ConsentManagementService;
import com.xbank.opf.party.application.service.ConsentScopeEnforcementService;
import com.xbank.opf.party.domain.model.Consent;
import com.xbank.opf.party.domain.model.ConsentScopeAuditPage;
import com.xbank.opf.party.domain.model.ConsentScopeAuditQuery;
import com.xbank.opf.party.domain.model.ConsentScopeAuditVerificationReport;
import com.xbank.opf.party.domain.model.ConsentScopeEnforcementDecision;
import com.xbank.opf.party.domain.model.ConsentScopeEnforcementException;
import com.xbank.opf.party.domain.model.ConsentStatus;
import com.xbank.opf.party.domain.model.ConsentTokenContext;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryAispDataAdapter;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryConsentRepository;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryConsentScopeAuditAdapter;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryConsentScopeIdempotencyAdapter;
import com.xbank.opf.party.infrastructure.adapter.out.telemetry.InMemoryConsentScopeObservabilityAdapter;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Set;

/**
 * Executable BDD scenario driver for {@code opf/opf_consent_scope_enforcement_followup_15.feature} (OPF-152).
 */
final class Opf152ConsentScopeAuditScenarioDriver {

    private static final String VALID_TRACEPARENT = "00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01";

    private InMemoryConsentRepository consentRepository;
    private ConsentManagementService consentService;
    private InMemoryConsentScopeAuditAdapter auditAdapter;
    private ConsentScopeEnforcementService enforcementService;
    private Consent activeConsent;

    private EnforceConsentScopeUseCase.EnforcedBalanceResult balanceResult;
    private EnforceConsentScopeUseCase.RevocationResult revocationResult;
    private ConsentScopeAuditPage auditPage;
    private ConsentScopeAuditVerificationReport verificationReport;

    private ConsentScopeEnforcementException scopeOverreachException;
    private ConsentScopeEnforcementException expiredConsentException;

    void prepareHappyScenario() {
        consentRepository = new InMemoryConsentRepository();
        consentService = new ConsentManagementService(consentRepository, 30L);
        auditAdapter = new InMemoryConsentScopeAuditAdapter(128);
        enforcementService = new ConsentScopeEnforcementService(
                consentRepository,
                new InMemoryAispDataAdapter(),
                auditAdapter,
                new InMemoryConsentScopeObservabilityAdapter(),
                new InMemoryConsentScopeIdempotencyAdapter(64),
                Clock.systemUTC(),
                true,
                50,
                0.25d,
                4,
                true,
                Duration.ofHours(1),
                false,
                true,
                50
        );
        activeConsent = consentService.authorizeConsent(
                consentService.createConsent("accounts balances", Duration.ofMinutes(30)).consentId());
        balanceResult = null;
        revocationResult = null;
        auditPage = null;
        verificationReport = null;
    }

    void processValidDomainRequest() {
        ConsentTokenContext token = ConsentTokenContext.authenticated(
                "tpp-bdd-152",
                Set.of("openfinance:accounts.read", "accounts", "balances"),
                activeConsent.consentId(),
                Instant.now().plusSeconds(600),
                true
        );
        balanceResult = enforcementService.enforceAndReadBalances(
                activeConsent.consentId(),
                "OPF-ACC-001",
                token,
                "ix-152-bdd-1",
                activeConsent.version(),
                VALID_TRACEPARENT,
                "idem-152-bdd-1"
        );
        revocationResult = enforcementService.revokeConsent(
                activeConsent.consentId(),
                activeConsent.version(),
                token,
                "ix-152-bdd-2",
                VALID_TRACEPARENT,
                "idem-152-bdd-2"
        );
        auditPage = enforcementService.queryAuditTrail(
                new ConsentScopeAuditQuery(activeConsent.consentId(), null, null, null, 10),
                VALID_TRACEPARENT
        );
        verificationReport = enforcementService.verifyAuditTrail(activeConsent.consentId(), VALID_TRACEPARENT);
    }

    void assertHappyOutcomeAudited() {
        assertNotNull(balanceResult);
        assertNotNull(revocationResult);
        assertEquals(ConsentStatus.REVOKED, revocationResult.status());
        assertNotNull(auditPage);
        assertTrue(auditPage.chainVerified());
        assertEquals(2, auditPage.entries().size());
        assertEquals(2, auditPage.totalMatching());
        assertFalse(auditPage.truncated());
        assertEquals(revocationResult.auditEntry().entryHash(), auditPage.headHash());

        assertNotNull(verificationReport);
        assertTrue(verificationReport.chainVerified());
        assertEquals(2L, verificationReport.totalEntriesVerified());
        assertEquals(2L, verificationReport.consentEntryCount());
        assertEquals(2L, verificationReport.grantedCount());
        assertEquals(0L, verificationReport.deniedCount());
        assertNull(verificationReport.firstBrokenSequence());
        assertEquals("", verificationReport.failureDetail());
    }

    void prepareOutOfPolicyScenario() {
        consentRepository = new InMemoryConsentRepository();
        consentService = new ConsentManagementService(consentRepository, 10L);
        auditAdapter = new InMemoryConsentScopeAuditAdapter(128);
        enforcementService = new ConsentScopeEnforcementService(
                consentRepository,
                new InMemoryAispDataAdapter(),
                auditAdapter,
                new InMemoryConsentScopeObservabilityAdapter(),
                new InMemoryConsentScopeIdempotencyAdapter(64),
                Clock.systemUTC(),
                true,
                50,
                0.25d,
                4,
                true,
                Duration.ofHours(1),
                false,
                true,
                50
        );
        activeConsent = consentService.authorizeConsent(
                consentService.createConsent("accounts", Duration.ofMinutes(10)).consentId());
        scopeOverreachException = null;
        expiredConsentException = null;
    }

    void validateOutOfPolicyRequest() {
        ConsentTokenContext token = ConsentTokenContext.authenticated(
                "tpp-bdd-152",
                Set.of("openfinance:accounts.read", "accounts", "balances"),
                activeConsent.consentId(),
                Instant.now().plus(Duration.ofHours(2)),
                true
        );
        try {
            enforcementService.enforceScope(
                    activeConsent.consentId(), "balances", token, "ix-152-neg-1", 1L, VALID_TRACEPARENT, null);
        } catch (ConsentScopeEnforcementException ex) {
            scopeOverreachException = ex;
        }

        ConsentScopeEnforcementService expiredViewService = new ConsentScopeEnforcementService(
                consentRepository,
                new InMemoryAispDataAdapter(),
                auditAdapter,
                new InMemoryConsentScopeObservabilityAdapter(),
                new InMemoryConsentScopeIdempotencyAdapter(64),
                Clock.fixed(Instant.now().plus(Duration.ofMinutes(20)), ZoneOffset.UTC),
                true,
                50,
                0.25d,
                4,
                true,
                Duration.ofHours(1),
                false,
                true,
                50
        );
        try {
            expiredViewService.enforceScope(
                    activeConsent.consentId(), "accounts", token, "ix-152-neg-2", null, VALID_TRACEPARENT, null);
        } catch (ConsentScopeEnforcementException ex) {
            expiredConsentException = ex;
        }
    }

    void assertDeniedFailClosedWithZeroCorruption() {
        assertNotNull(scopeOverreachException);
        assertEquals("CONSENT_SCOPE_INSUFFICIENT", scopeOverreachException.reasonCode());
        assertNotNull(expiredConsentException);
        assertEquals("CONSENT_EXPIRED", expiredConsentException.reasonCode());

        ConsentScopeAuditPage deniedPage = enforcementService.queryAuditTrail(
                new ConsentScopeAuditQuery(
                        activeConsent.consentId(),
                        ConsentScopeEnforcementDecision.Outcome.DENIED,
                        null,
                        null,
                        10),
                VALID_TRACEPARENT
        );
        assertTrue(deniedPage.chainVerified());
        assertEquals(2, deniedPage.entries().size());

        ConsentScopeAuditVerificationReport report =
                enforcementService.verifyAuditTrail(activeConsent.consentId(), VALID_TRACEPARENT);
        assertTrue(report.chainVerified());
        assertEquals(2L, report.deniedCount());
        assertEquals(0L, report.grantedCount());
        assertEquals(ConsentStatus.EXPIRED, consentRepository.findById(activeConsent.consentId()).orElseThrow().status());
    }
}
