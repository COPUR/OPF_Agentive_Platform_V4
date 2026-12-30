package com.xbank.opf.party.application.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.xbank.opf.party.application.port.in.EnforceConsentScopeUseCase;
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
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * OPF-137 input validation unit tests for fail-closed consent scope enforcement.
 */
class ConsentScopeInputValidationTest {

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
    void grantsValidatedMultiScopeRequestWhenConsentAndTokenIncludeAllRequestedScopes() {
        Consent consent = consentService.createConsent("accounts balances transactions", Duration.ofHours(1));
        consentService.authorizeConsent(consent.consentId());
        ConsentTokenContext token = ConsentTokenContext.authenticated(
                "tpp-aisp-137",
                Set.of("accounts", "balances"),
                consent.consentId(),
                BASE_TIME.plusSeconds(600),
                true
        );

        EnforceConsentScopeUseCase.EnforcedScopeResult result = service.enforceScope(
                consent.consentId(),
                "accounts balances",
                token,
                "ix-137-multi"
        );
        assertEquals(ConsentScopeEnforcementDecision.Outcome.GRANTED, result.decision().outcome());
        assertEquals("accounts balances", result.decision().requestedScope());
        assertTrue(service.verifyAuditIntegrity());

        // Missing one of the requested scopes in token must fail closed
        ConsentScopeEnforcementException partial = assertThrows(ConsentScopeEnforcementException.class, () ->
                service.enforceScope(consent.consentId(), "accounts transactions", token, "ix-137-partial"));
        assertEquals("TOKEN_SCOPE_INSUFFICIENT", partial.reasonCode());
    }

    @Test
    void rejectsMalformedConsentIdAccountIdInteractionIdAndClientIdFailClosedAndSanitizesAuditTrail() {
        Consent consent = consentService.createConsent("accounts balances", Duration.ofHours(1));
        consentService.authorizeConsent(consent.consentId());
        ConsentTokenContext token = ConsentTokenContext.authenticated(
                "tpp-aisp-137",
                Set.of("accounts", "balances"),
                consent.consentId(),
                BASE_TIME.plusSeconds(600),
                true
        );

        // 1. Malformed consentId (path traversal, CRLF, oversized)
        assertEquals("INVALID_CONSENT_ID", assertThrows(ConsentScopeEnforcementException.class, () ->
                service.enforceScope("../evil-consent", "accounts", token, "ix-137-1")).reasonCode());
        assertEquals("INVALID_CONSENT_ID", assertThrows(ConsentScopeEnforcementException.class, () ->
                service.enforceScope("c-123\r\nX-Injected: true", "accounts", token, "ix-137-2")).reasonCode());
        assertEquals("INVALID_CONSENT_ID", assertThrows(ConsentScopeEnforcementException.class, () ->
                service.enforceScope("c".repeat(129), "accounts", token, "ix-137-3")).reasonCode());

        // 2. Malformed accountId (blank, path traversal, oversized)
        assertEquals("INVALID_ACCOUNT_ID", assertThrows(ConsentScopeEnforcementException.class, () ->
                service.enforceAndReadBalances(consent.consentId(), " ", token, "ix-137-4")).reasonCode());
        assertEquals("INVALID_ACCOUNT_ID", assertThrows(ConsentScopeEnforcementException.class, () ->
                service.enforceAndReadBalances(consent.consentId(), "../OPF-ACC-001", token, "ix-137-5")).reasonCode());
        assertEquals("INVALID_ACCOUNT_ID", assertThrows(ConsentScopeEnforcementException.class, () ->
                service.enforceAndReadBalances(consent.consentId(), "A".repeat(65), token, "ix-137-6")).reasonCode());

        // 3. Malformed interactionId (CRLF header injection, whitespace, oversized)
        assertEquals("INVALID_INTERACTION_ID", assertThrows(ConsentScopeEnforcementException.class, () ->
                service.enforceScope(consent.consentId(), "accounts", token, "ix-137\r\nSet-Cookie: evil=1")).reasonCode());
        assertEquals("INVALID_INTERACTION_ID", assertThrows(ConsentScopeEnforcementException.class, () ->
                service.enforceScope(consent.consentId(), "accounts", token, "i".repeat(129))).reasonCode());

        // 4. Malformed clientId (blank or control chars)
        ConsentTokenContext blankClient = ConsentTokenContext.authenticated(
                " ", Set.of("accounts"), consent.consentId(), BASE_TIME.plusSeconds(600), true);
        assertEquals("INVALID_CLIENT_ID", assertThrows(ConsentScopeEnforcementException.class, () ->
                service.enforceScope(consent.consentId(), "accounts", blankClient, "ix-137-7")).reasonCode());
        ConsentTokenContext badClient = ConsentTokenContext.authenticated(
                "tpp\nbad", Set.of("accounts"), consent.consentId(), BASE_TIME.plusSeconds(600), true);
        assertEquals("INVALID_CLIENT_ID", assertThrows(ConsentScopeEnforcementException.class, () ->
                service.enforceScope(consent.consentId(), "accounts", badClient, "ix-137-8")).reasonCode());

        // 5. Malformed audit-trail query consentId
        assertThrows(ConsentScopeEnforcementException.class, () ->
                service.getAuditTrail("../bad-consent"));

        // Audit trail remains tamper-evident and contains zero raw CRLF control characters
        assertTrue(service.verifyAuditIntegrity());
        for (ConsentScopeAuditEntry entry : auditAdapter.findAll()) {
            assertFalse(entry.consentId() != null && (entry.consentId().contains("\r") || entry.consentId().contains("\n")));
            assertFalse(entry.interactionId() != null && (entry.interactionId().contains("\r") || entry.interactionId().contains("\n")));
        }
    }

    @Test
    void rejectsMalformedDuplicateAndOversizedScopeExpressionsFailClosed() {
        Consent consent = consentService.createConsent("accounts balances", Duration.ofHours(1));
        consentService.authorizeConsent(consent.consentId());
        ConsentTokenContext token = ConsentTokenContext.authenticated(
                "tpp-aisp-137",
                Set.of("accounts", "balances"),
                consent.consentId(),
                BASE_TIME.plusSeconds(600),
                true
        );

        // Control characters in scope
        assertEquals("INVALID_SCOPE_SYNTAX", assertThrows(ConsentScopeEnforcementException.class, () ->
                service.enforceScope(consent.consentId(), "accounts\r\nbalances", token, "ix-137-s1")).reasonCode());

        // Empty comma-separated segment
        assertEquals("INVALID_SCOPE_SYNTAX", assertThrows(ConsentScopeEnforcementException.class, () ->
                service.enforceScope(consent.consentId(), "accounts,,balances", token, "ix-137-s2")).reasonCode());

        // Leading/trailing comma
        assertEquals("INVALID_SCOPE_SYNTAX", assertThrows(ConsentScopeEnforcementException.class, () ->
                service.enforceScope(consent.consentId(), ",accounts", token, "ix-137-s3")).reasonCode());

        // Injection / illegal characters in scope token
        assertEquals("INVALID_SCOPE_SYNTAX", assertThrows(ConsentScopeEnforcementException.class, () ->
                service.enforceScope(consent.consentId(), "accounts;DROP TABLE", token, "ix-137-s4")).reasonCode());

        // Duplicate scope tokens (case-insensitive)
        assertEquals("DUPLICATE_SCOPE_TOKEN", assertThrows(ConsentScopeEnforcementException.class, () ->
                service.enforceScope(consent.consentId(), "accounts ACCOUNTS", token, "ix-137-s5")).reasonCode());

        // Oversized scope string (> 256 chars)
        assertEquals("SCOPE_PAYLOAD_TOO_LARGE", assertThrows(ConsentScopeEnforcementException.class, () ->
                service.enforceScope(consent.consentId(), "a".repeat(257), token, "ix-137-s6")).reasonCode());

        // Too many scope tokens (> 16)
        String manyTokens = String.join(" ",
                "s1", "s2", "s3", "s4", "s5", "s6", "s7", "s8",
                "s9", "s10", "s11", "s12", "s13", "s14", "s15", "s16", "s17");
        assertEquals("SCOPE_PAYLOAD_TOO_LARGE", assertThrows(ConsentScopeEnforcementException.class, () ->
                service.enforceScope(consent.consentId(), manyTokens, token, "ix-137-s7")).reasonCode());

        assertTrue(service.verifyAuditIntegrity());
    }

    @Test
    void coversValidatorEdgeCasesSanitizationAndExceptionFieldMetadata() {
        assertTrue(com.xbank.opf.party.domain.model.ConsentScopeInputValidator.validateConsentId(null).isPresent());
        assertTrue(com.xbank.opf.party.domain.model.ConsentScopeInputValidator.validateConsentId(" ").isPresent());
        assertTrue(com.xbank.opf.party.domain.model.ConsentScopeInputValidator.validateAccountId(null).isPresent());
        assertTrue(com.xbank.opf.party.domain.model.ConsentScopeInputValidator.validateAccountId("acc\u0007bad").isPresent());
        assertTrue(com.xbank.opf.party.domain.model.ConsentScopeInputValidator.validateInteractionId(null).isEmpty());
        assertTrue(com.xbank.opf.party.domain.model.ConsentScopeInputValidator.validateInteractionId(" ").isEmpty());
        assertTrue(com.xbank.opf.party.domain.model.ConsentScopeInputValidator.validateClientId(null).isPresent());
        assertTrue(com.xbank.opf.party.domain.model.ConsentScopeInputValidator.validateClientId("bad client").isPresent());
        assertTrue(com.xbank.opf.party.domain.model.ConsentScopeInputValidator.validateRequestedScope(null).isPresent());
        assertTrue(com.xbank.opf.party.domain.model.ConsentScopeInputValidator.validateRequestedScope(" ").isPresent());
        assertTrue(com.xbank.opf.party.domain.model.ConsentScopeInputValidator.validateRequestedScope("accounts,").isPresent());
        assertEquals(null, com.xbank.opf.party.domain.model.ConsentScopeInputValidator.sanitizeForAudit(null));
        assertEquals("clean", com.xbank.opf.party.domain.model.ConsentScopeInputValidator.sanitizeForAudit("cl\u0000e\u007fan"));

        ConsentTokenContext token = ConsentTokenContext.authenticated(
                "tpp-137", Set.of("accounts"), "c-1", BASE_TIME.plusSeconds(60), true);
        assertFalse(token.hasAllScopes(null));
        assertFalse(token.hasAllScopes(Set.of()));

        com.xbank.opf.party.domain.model.ConsentScopeInputValidationException ex =
                new com.xbank.opf.party.domain.model.ConsentScopeInputValidationException(
                        "INVALID_ACCOUNT_ID", "bad account", "aud-1", "hash-1", "accountId");
        assertEquals("accountId", ex.fieldName());
    }
}
