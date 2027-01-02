package com.xbank.opf.party.infrastructure.bdd;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.xbank.opf.party.application.port.in.EnforceConsentScopeUseCase;
import com.xbank.opf.party.application.service.ConsentManagementService;
import com.xbank.opf.party.application.service.ConsentScopeEnforcementService;
import com.xbank.opf.party.domain.model.Consent;
import com.xbank.opf.party.domain.model.ConsentEnforcementFailureCategory;
import com.xbank.opf.party.domain.model.ConsentObservabilitySnapshot;
import com.xbank.opf.party.domain.model.ConsentScopeAuditEntry;
import com.xbank.opf.party.domain.model.ConsentScopeEnforcementDecision;
import com.xbank.opf.party.domain.model.ConsentScopeEnforcementException;
import com.xbank.opf.party.domain.model.ConsentScopeTelemetryEvent;
import com.xbank.opf.party.domain.model.ConsentStatus;
import com.xbank.opf.party.domain.model.ConsentTokenContext;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryAispDataAdapter;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryConsentRepository;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryConsentScopeAuditAdapter;
import com.xbank.opf.party.infrastructure.adapter.out.telemetry.InMemoryConsentScopeObservabilityAdapter;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Set;

/**
 * Executable BDD scenario driver for {@code opf/opf_consent_scope_enforcement_followup_11.feature} (OPF-147).
 */
final class Opf147ConsentScopeObservabilityScenarioDriver {

    private static final String VALID_TRACEPARENT = "00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01";
    private static final Instant BASE_TIME = Instant.parse("2027-01-02T10:00:00Z");

    private InMemoryConsentRepository consentRepository;
    private ConsentManagementService consentService;
    private InMemoryConsentScopeAuditAdapter auditAdapter;
    private InMemoryConsentScopeObservabilityAdapter observabilityAdapter;
    private ConsentScopeEnforcementService enforcementService;
    private Consent activeConsent;
    private EnforceConsentScopeUseCase.EnforcedBalanceResult happyResult;
    private ConsentScopeEnforcementException scopeOverreachException;
    private ConsentScopeEnforcementException expiredConsentException;

    void prepareHappyScenario() {
        Clock clock = Clock.fixed(BASE_TIME, ZoneOffset.UTC);
        consentRepository = new InMemoryConsentRepository();
        consentService = new ConsentManagementService(consentRepository, clock, Duration.ofMinutes(30));
        auditAdapter = new InMemoryConsentScopeAuditAdapter();
        observabilityAdapter = new InMemoryConsentScopeObservabilityAdapter();
        enforcementService = new ConsentScopeEnforcementService(
                consentRepository,
                new InMemoryAispDataAdapter(),
                auditAdapter,
                observabilityAdapter,
                clock,
                true,
                50,
                0.25d,
                4
        );
        Consent created = consentService.createConsent("accounts balances", Duration.ofMinutes(30));
        activeConsent = consentService.authorizeConsent(created.consentId());
        happyResult = null;
        scopeOverreachException = null;
        expiredConsentException = null;
    }

    void processValidDomainRequest() {
        ConsentTokenContext token = ConsentTokenContext.authenticated(
                "tpp-bdd-147",
                Set.of("openfinance:accounts.read", "balances"),
                activeConsent.consentId(),
                BASE_TIME.plusSeconds(600),
                true
        );
        happyResult = enforcementService.enforceAndReadBalances(
                activeConsent.consentId(),
                "OPF-ACC-001",
                token,
                "ix-bdd-147-happy",
                activeConsent.version(),
                VALID_TRACEPARENT
        );
    }

    void assertHappyOutcomeAudited() {
        assertNotNull(happyResult);
        assertEquals(ConsentScopeEnforcementDecision.Outcome.GRANTED, happyResult.decision().outcome());
        assertFalse(happyResult.balances().isEmpty());
        assertTrue(enforcementService.verifyAuditIntegrity());

        ConsentObservabilitySnapshot snapshot = enforcementService.getObservabilityDiagnostics();
        assertEquals(ConsentObservabilitySnapshot.HEALTH_HEALTHY, snapshot.healthStatus());
        assertTrue(snapshot.auditChainVerified());
        assertEquals(1L, snapshot.totalRequests());
        assertEquals(1L, snapshot.grantedCount());
        assertEquals(0L, snapshot.deniedCount());
        assertEquals(1L, snapshot.reasonCodeCounts().get("CONSENT_SCOPE_GRANTED"));
        assertTrue(snapshot.recentFailures().isEmpty());
    }

    void prepareOutOfPolicyScenario() {
        Clock clock = Clock.fixed(BASE_TIME, ZoneOffset.UTC);
        consentRepository = new InMemoryConsentRepository();
        consentService = new ConsentManagementService(consentRepository, clock, Duration.ofMinutes(10));
        auditAdapter = new InMemoryConsentScopeAuditAdapter();
        observabilityAdapter = new InMemoryConsentScopeObservabilityAdapter();
        enforcementService = new ConsentScopeEnforcementService(
                consentRepository,
                new InMemoryAispDataAdapter(),
                auditAdapter,
                observabilityAdapter,
                clock,
                true,
                50,
                0.25d,
                4
        );
        Consent created = consentService.createConsent("accounts", Duration.ofMinutes(10));
        activeConsent = consentService.authorizeConsent(created.consentId());
        scopeOverreachException = null;
        expiredConsentException = null;
    }

    void validateOutOfPolicyRequest() {
        ConsentTokenContext token = ConsentTokenContext.authenticated(
                "tpp-bdd-147",
                Set.of("openfinance:accounts.read", "accounts", "balances"),
                activeConsent.consentId(),
                BASE_TIME.plus(Duration.ofHours(1)),
                true
        );
        try {
            enforcementService.enforceScope(
                    activeConsent.consentId(),
                    "balances",
                    token,
                    "ix-bdd-147-overreach",
                    activeConsent.version(),
                    VALID_TRACEPARENT
            );
        } catch (ConsentScopeEnforcementException ex) {
            scopeOverreachException = ex;
        }

        ConsentScopeEnforcementService expiredViewService = new ConsentScopeEnforcementService(
                consentRepository,
                new InMemoryAispDataAdapter(),
                auditAdapter,
                observabilityAdapter,
                Clock.fixed(BASE_TIME.plus(Duration.ofMinutes(20)), ZoneOffset.UTC),
                true,
                50,
                0.25d,
                4
        );
        try {
            expiredViewService.enforceScope(
                    activeConsent.consentId(),
                    "accounts",
                    token,
                    "ix-bdd-147-expired",
                    null,
                    VALID_TRACEPARENT
            );
        } catch (ConsentScopeEnforcementException ex) {
            expiredConsentException = ex;
        }
    }

    void assertDeniedFailClosedWithZeroCorruption() {
        assertNotNull(scopeOverreachException, "Scope overreach must fail closed");
        assertEquals("CONSENT_SCOPE_INSUFFICIENT", scopeOverreachException.reasonCode());
        assertEquals(ConsentEnforcementFailureCategory.SCOPE_VIOLATION, scopeOverreachException.failureCategory());
        assertFalse(scopeOverreachException.retryable());
        assertEquals("4bf92f3577b34da6a3ce929d0e0e4736", scopeOverreachException.traceId());

        assertNotNull(expiredConsentException, "Expired consent must fail closed");
        assertEquals("CONSENT_EXPIRED", expiredConsentException.reasonCode());
        assertEquals(ConsentEnforcementFailureCategory.CONSENT_STATE_FAILURE, expiredConsentException.failureCategory());
        assertFalse(expiredConsentException.retryable());

        Consent persisted = consentRepository.findById(activeConsent.consentId()).orElseThrow();
        assertEquals(ConsentStatus.EXPIRED, persisted.status());
        assertTrue(enforcementService.verifyAuditIntegrity());

        List<ConsentScopeAuditEntry> trail = enforcementService.getAuditTrail(activeConsent.consentId());
        assertEquals(2, trail.size());
        assertEquals(ConsentScopeEnforcementDecision.Outcome.DENIED, trail.get(0).outcome());
        assertEquals(ConsentScopeEnforcementDecision.Outcome.DENIED, trail.get(1).outcome());

        List<ConsentScopeTelemetryEvent> failures = enforcementService.getRecentFailures(activeConsent.consentId(), 10);
        assertEquals(2, failures.size());
        assertEquals("CONSENT_SCOPE_INSUFFICIENT", failures.get(0).reasonCode());
        assertEquals("CONSENT_EXPIRED", failures.get(1).reasonCode());
    }
}
