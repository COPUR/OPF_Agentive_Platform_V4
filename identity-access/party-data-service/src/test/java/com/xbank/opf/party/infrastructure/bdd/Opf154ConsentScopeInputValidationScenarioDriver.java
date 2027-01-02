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
import com.xbank.opf.party.domain.model.ConsentInputValidationPolicy;
import com.xbank.opf.party.domain.model.ConsentInputValidationReport;
import com.xbank.opf.party.domain.model.ConsentObservabilitySnapshot;
import com.xbank.opf.party.domain.model.ConsentScopeAuditEntry;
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
import java.util.List;
import java.util.Set;

/**
 * Executable BDD scenario driver for {@code opf/opf_consent_scope_enforcement_followup_17.feature} (OPF-154).
 */
final class Opf154ConsentScopeInputValidationScenarioDriver {

    private static final String VALID_TRACEPARENT = "00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01";

    private InMemoryConsentRepository consentRepository;
    private ConsentManagementService consentService;
    private InMemoryConsentScopeAuditAdapter auditAdapter;
    private InMemoryConsentScopeObservabilityAdapter observabilityAdapter;
    private InMemoryConsentScopeIdempotencyAdapter idempotencyAdapter;
    private ConsentScopeEnforcementService enforcementService;
    private Consent activeConsent;

    private ConsentInputValidationReport validPreflightReport;
    private EnforceConsentScopeUseCase.EnforcedScopeResult enforcedScopeResult;
    private EnforceConsentScopeUseCase.EnforcedBalanceResult enforcedBalanceResult;

    private ConsentScopeEnforcementException malformedInputException;
    private ConsentScopeEnforcementException scopeOverreachException;
    private ConsentScopeEnforcementException expiredConsentException;

    void prepareHappyScenario() {
        consentRepository = new InMemoryConsentRepository();
        consentService = new ConsentManagementService(consentRepository, 30L);
        auditAdapter = new InMemoryConsentScopeAuditAdapter();
        observabilityAdapter = new InMemoryConsentScopeObservabilityAdapter();
        idempotencyAdapter = new InMemoryConsentScopeIdempotencyAdapter(128);
        enforcementService = new ConsentScopeEnforcementService(
                consentRepository,
                new InMemoryAispDataAdapter(),
                auditAdapter,
                observabilityAdapter,
                idempotencyAdapter,
                Clock.systemUTC(),
                true,
                50,
                0.25d,
                4,
                true,
                Duration.ofHours(1),
                false,
                ConsentInputValidationPolicy.defaults()
        );
        Consent created = consentService.createConsent("accounts balances", Duration.ofMinutes(30));
        activeConsent = consentService.authorizeConsent(created.consentId());
        validPreflightReport = null;
        enforcedScopeResult = null;
        enforcedBalanceResult = null;
        malformedInputException = null;
        scopeOverreachException = null;
        expiredConsentException = null;
    }

    void processValidDomainRequest() {
        ConsentTokenContext token = ConsentTokenContext.authenticated(
                "tpp-bdd-154",
                Set.of("openfinance:accounts.read", "accounts", "balances"),
                activeConsent.consentId(),
                Instant.now().plusSeconds(600),
                true
        );
        validPreflightReport = enforcementService.validateEnforcementInput(
                "ENFORCE_SCOPE",
                activeConsent.consentId(),
                "balances, accounts",
                null,
                activeConsent.version(),
                token,
                "ix-bdd-154-preflight",
                VALID_TRACEPARENT,
                "idem-bdd-154-1"
        );
        enforcedScopeResult = enforcementService.enforceScope(
                activeConsent.consentId(),
                "balances, accounts",
                token,
                "ix-bdd-154-scope",
                activeConsent.version(),
                VALID_TRACEPARENT,
                "idem-bdd-154-scope"
        );
        enforcedBalanceResult = enforcementService.enforceAndReadBalances(
                activeConsent.consentId(),
                "OPF-ACC-001",
                token,
                "ix-bdd-154-bal",
                activeConsent.version(),
                VALID_TRACEPARENT,
                "idem-bdd-154-bal"
        );
    }

    void assertHappyOutcomeAudited() {
        assertNotNull(validPreflightReport);
        assertTrue(validPreflightReport.valid());
        assertEquals("INPUT_VALID", validPreflightReport.primaryReasonCode());
        assertEquals("accounts balances", validPreflightReport.normalizedScope());
        assertEquals(0, validPreflightReport.violationCount());
        assertFalse(validPreflightReport.auditId().isBlank());
        assertFalse(validPreflightReport.auditHash().isBlank());

        assertNotNull(enforcedScopeResult);
        assertEquals(ConsentScopeEnforcementDecision.Outcome.GRANTED, enforcedScopeResult.decision().outcome());
        assertNotNull(enforcedBalanceResult);
        assertEquals(ConsentScopeEnforcementDecision.Outcome.GRANTED, enforcedBalanceResult.decision().outcome());
        assertFalse(enforcedBalanceResult.balances().isEmpty());

        assertTrue(enforcementService.verifyAuditIntegrity());
        List<ConsentScopeAuditEntry> trail = enforcementService.getAuditTrail(activeConsent.consentId());
        assertEquals(3, trail.size());

        ConsentObservabilitySnapshot snapshot = enforcementService.getObservabilityDiagnostics();
        assertEquals(ConsentObservabilitySnapshot.HEALTH_HEALTHY, snapshot.healthStatus());
        assertEquals(3L, snapshot.totalRequests());
        assertEquals(3L, snapshot.grantedCount());
        assertEquals(0L, snapshot.deniedCount());
    }

    void prepareOutOfPolicyScenario() {
        consentRepository = new InMemoryConsentRepository();
        consentService = new ConsentManagementService(consentRepository, 10L);
        auditAdapter = new InMemoryConsentScopeAuditAdapter();
        observabilityAdapter = new InMemoryConsentScopeObservabilityAdapter();
        idempotencyAdapter = new InMemoryConsentScopeIdempotencyAdapter(128);
        enforcementService = new ConsentScopeEnforcementService(
                consentRepository,
                new InMemoryAispDataAdapter(),
                auditAdapter,
                observabilityAdapter,
                idempotencyAdapter,
                Clock.systemUTC(),
                true,
                50,
                0.25d,
                4,
                true,
                Duration.ofHours(1),
                false,
                ConsentInputValidationPolicy.defaults()
        );
        Consent created = consentService.createConsent("accounts", Duration.ofMinutes(10));
        activeConsent = consentService.authorizeConsent(created.consentId());
        malformedInputException = null;
        scopeOverreachException = null;
        expiredConsentException = null;
    }

    void validateOutOfPolicyRequest() {
        ConsentTokenContext token = ConsentTokenContext.authenticated(
                "tpp-bdd-154",
                Set.of("openfinance:accounts.read", "accounts", "balances"),
                activeConsent.consentId(),
                Instant.now().plus(Duration.ofHours(2)),
                true
        );

        // 1. Malformed accountId injection attempt fails closed before repo/balance access
        try {
            enforcementService.enforceAndReadBalances(
                    activeConsent.consentId(),
                    "../OPF-ACC-001\r\nX-Injected: 1",
                    token,
                    "ix-bdd-154-malformed",
                    activeConsent.version(),
                    VALID_TRACEPARENT,
                    null
            );
        } catch (ConsentScopeEnforcementException ex) {
            malformedInputException = ex;
        }

        // 2. Scope overreach fails closed with 403 CONSENT_SCOPE_INSUFFICIENT
        try {
            enforcementService.enforceScope(
                    activeConsent.consentId(),
                    "balances",
                    token,
                    "ix-bdd-154-overreach",
                    activeConsent.version(),
                    VALID_TRACEPARENT,
                    null
            );
        } catch (ConsentScopeEnforcementException ex) {
            scopeOverreachException = ex;
        }

        // 3. Expired consent fails closed with 403 CONSENT_EXPIRED
        ConsentScopeEnforcementService expiredViewService = new ConsentScopeEnforcementService(
                consentRepository,
                new InMemoryAispDataAdapter(),
                auditAdapter,
                observabilityAdapter,
                idempotencyAdapter,
                Clock.fixed(Instant.now().plus(Duration.ofMinutes(20)), ZoneOffset.UTC),
                true,
                50,
                0.25d,
                4,
                true,
                Duration.ofHours(1),
                false,
                ConsentInputValidationPolicy.defaults()
        );
        try {
            expiredViewService.enforceScope(
                    activeConsent.consentId(),
                    "accounts",
                    token,
                    "ix-bdd-154-expired",
                    null,
                    VALID_TRACEPARENT,
                    null
            );
        } catch (ConsentScopeEnforcementException ex) {
            expiredConsentException = ex;
        }
    }

    void assertDeniedFailClosedWithZeroCorruption() {
        assertNotNull(malformedInputException, "Malformed accountId must fail closed");
        assertEquals("INVALID_ACCOUNT_ID", malformedInputException.reasonCode());
        assertEquals(ConsentEnforcementFailureCategory.VALIDATION_FAILURE, malformedInputException.failureCategory());
        assertFalse(malformedInputException.retryable());

        assertNotNull(scopeOverreachException, "Scope overreach must fail closed");
        assertEquals("CONSENT_SCOPE_INSUFFICIENT", scopeOverreachException.reasonCode());
        assertEquals(ConsentEnforcementFailureCategory.SCOPE_VIOLATION, scopeOverreachException.failureCategory());

        assertNotNull(expiredConsentException, "Expired consent must fail closed");
        assertEquals("CONSENT_EXPIRED", expiredConsentException.reasonCode());
        assertEquals(ConsentEnforcementFailureCategory.CONSENT_STATE_FAILURE, expiredConsentException.failureCategory());

        Consent persisted = consentRepository.findById(activeConsent.consentId()).orElseThrow();
        assertEquals(ConsentStatus.EXPIRED, persisted.status());
        assertTrue(enforcementService.verifyAuditIntegrity());
        assertEquals(3, enforcementService.getAuditTrail(activeConsent.consentId()).size());
    }
}
