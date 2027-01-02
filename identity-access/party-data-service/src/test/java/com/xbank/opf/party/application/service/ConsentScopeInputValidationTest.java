package com.xbank.opf.party.application.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.xbank.opf.party.application.port.in.EnforceConsentScopeUseCase;
import com.xbank.opf.party.domain.model.AispAccount;
import com.xbank.opf.party.domain.model.AispBalance;
import com.xbank.opf.party.domain.model.AispTransaction;
import com.xbank.opf.party.domain.model.Consent;
import com.xbank.opf.party.domain.model.ConsentEnforcementFailureCategory;
import com.xbank.opf.party.domain.model.ConsentInputValidationDisabledException;
import com.xbank.opf.party.domain.model.ConsentInputValidationPolicy;
import com.xbank.opf.party.domain.model.ConsentInputValidationReport;
import com.xbank.opf.party.domain.model.ConsentInputValidator;
import com.xbank.opf.party.domain.model.ConsentInputViolation;
import com.xbank.opf.party.domain.model.ConsentObservabilitySnapshot;
import com.xbank.opf.party.domain.model.ConsentScopeEnforcementDecision;
import com.xbank.opf.party.domain.model.ConsentScopeEnforcementException;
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
import java.util.List;
import java.util.Optional;
import java.util.Set;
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
 * Unit, domain, boundary, kill-switch, Twelve-Factor config, and Layer 1 I/O budget tests for OPF-154.
 */
class ConsentScopeInputValidationTest {

    private static final Instant BASE_TIME = Instant.parse("2027-01-02T20:30:00Z");
    private static final String VALID_TRACEPARENT = "00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01";

    private InMemoryConsentRepository backingRepo;
    private ConsentManagementService consentService;
    private InMemoryConsentScopeAuditAdapter auditAdapter;
    private InMemoryConsentScopeObservabilityAdapter observabilityAdapter;
    private InMemoryConsentScopeIdempotencyAdapter idempotencyAdapter;
    private AtomicInteger repoReads;
    private AtomicInteger balanceFetches;
    private ConsentScopeEnforcementService service;
    private Consent activeConsent;
    private ConsentTokenContext validToken;

    @BeforeEach
    void setUp() {
        Clock fixedClock = Clock.fixed(BASE_TIME, ZoneOffset.UTC);
        backingRepo = new InMemoryConsentRepository();
        consentService = new ConsentManagementService(backingRepo, fixedClock, Duration.ofMinutes(30));
        auditAdapter = new InMemoryConsentScopeAuditAdapter();
        observabilityAdapter = new InMemoryConsentScopeObservabilityAdapter();
        idempotencyAdapter = new InMemoryConsentScopeIdempotencyAdapter(64);
        repoReads = new AtomicInteger();
        balanceFetches = new AtomicInteger();

        ConsentRepositoryPort countingRepo = new ConsentRepositoryPort() {
            @Override
            public Consent save(Consent consent) {
                return backingRepo.save(consent);
            }

            @Override
            public Optional<Consent> findById(String consentId) {
                repoReads.incrementAndGet();
                return backingRepo.findById(consentId);
            }

            @Override
            public boolean compareAndSet(Consent updated, long expectedVersion) {
                return backingRepo.compareAndSet(updated, expectedVersion);
            }
        };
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

        activeConsent = consentService.authorizeConsent(
                consentService.createConsent("accounts balances", Duration.ofHours(1)).consentId());
        repoReads.set(0);
        balanceFetches.set(0);

        service = new ConsentScopeEnforcementService(
                countingRepo,
                countingAisp,
                auditAdapter,
                observabilityAdapter,
                idempotencyAdapter,
                fixedClock,
                true,
                50,
                0.80d,
                4,
                true,
                Duration.ofMinutes(30),
                false,
                ConsentInputValidationPolicy.defaults()
        );
        validToken = ConsentTokenContext.authenticated(
                "tpp-154-01",
                Set.of("openfinance:accounts.read", "accounts", "balances"),
                activeConsent.consentId(),
                BASE_TIME.plusSeconds(1200),
                true
        );
    }

    @Test
    void validatesPolicyBoundsViolationsReportInvariantsAndFailureTaxonomy() {
        ConsentInputValidationPolicy defaults = ConsentInputValidationPolicy.defaults();
        assertTrue(defaults.enabled());
        assertEquals(128, defaults.maxConsentIdLength());
        assertEquals(128, defaults.maxAccountIdLength());
        assertEquals(128, defaults.maxInteractionIdLength());
        assertEquals(256, defaults.maxScopeLength());
        assertEquals(9, defaults.maxScopeTokens());
        assertEquals(128, defaults.maxIdempotencyKeyLength());
        assertTrue(defaults.rejectDuplicateScopes());
        assertFalse(defaults.strictTraceparent());

        // Policy bound guards fail fast
        assertThrows(IllegalArgumentException.class, () ->
                new ConsentInputValidationPolicy(true, 15, 128, 128, 256, 9, 128, true, false));
        assertThrows(IllegalArgumentException.class, () ->
                new ConsentInputValidationPolicy(true, 257, 128, 128, 256, 9, 128, true, false));
        assertThrows(IllegalArgumentException.class, () ->
                new ConsentInputValidationPolicy(true, 128, 10, 128, 256, 9, 128, true, false));
        assertThrows(IllegalArgumentException.class, () ->
                new ConsentInputValidationPolicy(true, 128, 128, 300, 256, 9, 128, true, false));
        assertThrows(IllegalArgumentException.class, () ->
                new ConsentInputValidationPolicy(true, 128, 128, 128, 8, 9, 128, true, false));
        assertThrows(IllegalArgumentException.class, () ->
                new ConsentInputValidationPolicy(true, 128, 128, 128, 2000, 9, 128, true, false));
        assertThrows(IllegalArgumentException.class, () ->
                new ConsentInputValidationPolicy(true, 128, 128, 128, 256, 0, 128, true, false));
        assertThrows(IllegalArgumentException.class, () ->
                new ConsentInputValidationPolicy(true, 128, 128, 128, 256, 33, 128, true, false));
        assertThrows(IllegalArgumentException.class, () ->
                new ConsentInputValidationPolicy(true, 128, 128, 128, 256, 9, 8, true, false));

        // Violation and Report record invariants
        ConsentInputViolation v = new ConsentInputViolation("consentId", "INVALID_CONSENT_ID", "Bad consent ID");
        assertEquals("consentId", v.field());
        assertEquals("INVALID_CONSENT_ID", v.code());
        assertThrows(IllegalArgumentException.class, () -> new ConsentInputViolation(" ", "CODE", "msg"));
        assertThrows(IllegalArgumentException.class, () -> new ConsentInputViolation("f", " ", "msg"));
        assertThrows(IllegalArgumentException.class, () -> new ConsentInputViolation("f", "CODE", " "));

        ConsentInputValidationReport invalidReport = ConsentInputValidationReport.invalid(
                "ENFORCE_SCOPE", "Bearer secret-consent", List.of(v), "aud-1", "hash-1", VALID_TRACEPARENT, BASE_TIME);
        assertFalse(invalidReport.valid());
        assertEquals(1, invalidReport.violationCount());
        assertEquals("INVALID_CONSENT_ID", invalidReport.primaryReasonCode());
        assertEquals("[REDACTED]", invalidReport.consentId());
        assertThrows(IllegalArgumentException.class, () ->
                ConsentInputValidationReport.invalid("ENFORCE_SCOPE", "c-1", List.of(), "aud-1", "hash-1", VALID_TRACEPARENT, BASE_TIME));

        // Failure taxonomy classification for OPF-154 codes
        assertEquals(ConsentEnforcementFailureCategory.NONE,
                ConsentEnforcementFailureCategory.classify("INPUT_VALID"));
        for (String code : List.of(
                "INVALID_CONSENT_ID",
                "INVALID_ACCOUNT_ID",
                "INVALID_INTERACTION_ID",
                "INVALID_EXPECTED_VERSION",
                "INVALID_TRACEPARENT",
                "INVALID_OPERATION",
                "MALFORMED_REQUEST_PAYLOAD",
                "INVALID_QUERY_PARAMETER"
        )) {
            assertEquals(ConsentEnforcementFailureCategory.VALIDATION_FAILURE,
                    ConsentEnforcementFailureCategory.classify(code), "Mismatch for " + code);
        }
        assertEquals(ConsentEnforcementFailureCategory.SYSTEM_FAILURE,
                ConsentEnforcementFailureCategory.classify("CONSENT_INPUT_VALIDATION_DISABLED"));

        ConsentInputValidationDisabledException disEx =
                new ConsentInputValidationDisabledException("Input validation disabled");
        assertEquals("CONSENT_INPUT_VALIDATION_DISABLED", disEx.reasonCode());

        // Direct validator edge cases (allow duplicates when rejectDuplicateScopes=false, control chars, length limits)
        ConsentInputValidationPolicy dupAllowedPolicy = new ConsentInputValidationPolicy(
                true, 32, 32, 32, 64, 3, 32, false, true);
        ConsentInputValidator validator = new ConsentInputValidator(dupAllowedPolicy);
        assertTrue(validator.validateRequestedScope("balances balances").isValid());
        assertEquals("balances", validator.validateRequestedScope("balances balances").parsedScope().asOAuthScope());
        assertFalse(validator.validateRequestedScope("accounts balances transactions party").isValid());
        assertFalse(validator.validateRequestedScope("accounts\0balances").isValid());
        assertFalse(validator.validateRequestedScope(",balances").isValid());
        assertFalse(validator.validateRequestedScope("balances,").isValid());
        assertFalse(validator.validateRequestedScope("accounts;DROP").isValid());
        assertTrue(validator.validateConsentId("c".repeat(33), false).isPresent());
        assertTrue(validator.validateAccountId("a".repeat(33), false).isPresent());
        assertTrue(validator.validateInteractionId("x".repeat(33)).isPresent());
        assertTrue(validator.validateInteractionId("dpop-proof").isEmpty());
        assertTrue(validator.validateInteractionId("DPoP proof-secret").isPresent());
        assertTrue(validator.validateInteractionId("ix-token=abc").isPresent());
        assertTrue(validator.validateInteractionId("ix-secret=xyz").isPresent());
        assertTrue(validator.validateInteractionId("..bad").isPresent());
        assertTrue(validator.validateIdempotencyKey("k".repeat(33)).isPresent());
        assertTrue(validator.validateIdempotencyKey("ok-key-1").isEmpty());
        assertTrue(validator.validateTraceparent("00-bad").isPresent());
        assertTrue(validator.validateTraceparent(VALID_TRACEPARENT).isEmpty());
        assertTrue(validator.validateTraceparent("t\r\nInject: 1").isPresent());
        assertTrue(validator.validateTraceparent("x".repeat(129)).isPresent());
        assertTrue(validator.validateExpectedVersion(0L).isEmpty());
        assertTrue(validator.validateExpectedVersion(-1L).isPresent());
        assertFalse(validator.validatePreflight("UNKNOWN_OP", "c-1", "balances", null, 1L, "ix-1", VALID_TRACEPARENT, null).isEmpty());
        assertTrue(validator.validatePreflight(null, "c-1", "balances", null, 1L, "ix-1", VALID_TRACEPARENT, null).isEmpty());
        assertTrue(validator.validatePreflight("REVOKE_CONSENT", "c-1", null, null, 1L, "ix-1", VALID_TRACEPARENT, "idem-1").isEmpty());
    }

    @Test
    void rejectsMalformedInputsAcrossAllOperationsWithZeroRepoReadsAndNormalizesValidCommaScopes() {
        // 1. Malformed consentId on enforceScope, enforceAndReadBalances, revokeConsent, getIdempotencyRecord, getAuditTrail, getRecentFailures
        ConsentTokenContext badCidTok = ConsentTokenContext.authenticated(
                "tpp-154-01", Set.of("accounts", "balances"), "bad cid/..", BASE_TIME.plusSeconds(600), true);
        assertEquals("INVALID_CONSENT_ID", assertThrows(ConsentScopeEnforcementException.class, () ->
                service.enforceScope("bad cid/..", "balances", badCidTok, "ix-1", 1L, VALID_TRACEPARENT, null)).reasonCode());
        assertEquals("INVALID_CONSENT_ID", assertThrows(ConsentScopeEnforcementException.class, () ->
                service.enforceAndReadBalances("bad cid/..", "OPF-ACC-001", badCidTok, "ix-2", 1L, VALID_TRACEPARENT, null)).reasonCode());
        assertEquals("INVALID_CONSENT_ID", assertThrows(ConsentScopeEnforcementException.class, () ->
                service.revokeConsent("bad cid/..", 1L, badCidTok, "ix-3", VALID_TRACEPARENT, null)).reasonCode());
        assertEquals("INVALID_CONSENT_ID", assertThrows(ConsentScopeEnforcementException.class, () ->
                service.getIdempotencyRecord("bad cid/..", "idem-1", badCidTok)).reasonCode());
        assertThrows(IllegalArgumentException.class, () -> service.getAuditTrail("../etc/passwd"));
        assertThrows(IllegalArgumentException.class, () -> service.getRecentFailures("../etc/passwd", 5));

        // 2. Blank and malformed accountId on UNKEYED and KEYED enforceAndReadBalances
        assertEquals("INVALID_SCOPE_REQUEST", assertThrows(ConsentScopeEnforcementException.class, () ->
                service.enforceAndReadBalances(activeConsent.consentId(), "   ", validToken, "ix-bal-blank", 1L, VALID_TRACEPARENT, null)).reasonCode());
        assertEquals("INVALID_ACCOUNT_ID", assertThrows(ConsentScopeEnforcementException.class, () ->
                service.enforceAndReadBalances(activeConsent.consentId(), "../OPF-ACC-001", validToken, "ix-bal-trav", 1L, VALID_TRACEPARENT, null)).reasonCode());
        assertEquals("INVALID_ACCOUNT_ID", assertThrows(ConsentScopeEnforcementException.class, () ->
                service.enforceAndReadBalances(activeConsent.consentId(), "ACC\r\nBad", validToken, "ix-bal-crlf", 1L, VALID_TRACEPARENT, "idem-bal-crlf")).reasonCode());

        // 3. CRLF / oversized / secret-bearing interactionId and control-char traceparent
        assertEquals("INVALID_INTERACTION_ID", assertThrows(ConsentScopeEnforcementException.class, () ->
                service.enforceScope(activeConsent.consentId(), "balances", validToken, "ix\r\nInject: 1", 1L, VALID_TRACEPARENT, null)).reasonCode());
        assertEquals("INVALID_INTERACTION_ID", assertThrows(ConsentScopeEnforcementException.class, () ->
                service.revokeConsent(activeConsent.consentId(), 1L, validToken, "Bearer eyJabc", VALID_TRACEPARENT, null)).reasonCode());
        assertEquals("INVALID_TRACEPARENT", assertThrows(ConsentScopeEnforcementException.class, () ->
                service.enforceScope(activeConsent.consentId(), "balances", validToken, "ix-tp-crlf", 1L, "00-abc\r\nX: 1", null)).reasonCode());

        // 4. Negative expectedVersion on enforceScope, enforceAndReadBalances, and revokeConsent
        assertEquals("INVALID_EXPECTED_VERSION", assertThrows(ConsentScopeEnforcementException.class, () ->
                service.enforceScope(activeConsent.consentId(), "balances", validToken, "ix-neg-1", -1L, VALID_TRACEPARENT, null)).reasonCode());
        assertEquals("INVALID_EXPECTED_VERSION", assertThrows(ConsentScopeEnforcementException.class, () ->
                service.enforceAndReadBalances(activeConsent.consentId(), "OPF-ACC-001", validToken, "ix-neg-2", -2L, VALID_TRACEPARENT, null)).reasonCode());
        assertEquals("INVALID_EXPECTED_VERSION", assertThrows(ConsentScopeEnforcementException.class, () ->
                service.revokeConsent(activeConsent.consentId(), -3L, validToken, "ix-neg-3", VALID_TRACEPARENT, null)).reasonCode());

        // 5. Malformed scope strings (duplicates, empty comma segments, control chars, oversized, injection chars)
        assertEquals("INVALID_SCOPE_REQUEST", assertThrows(ConsentScopeEnforcementException.class, () ->
                service.enforceScope(activeConsent.consentId(), "balances balances", validToken, "ix-dup", 1L, VALID_TRACEPARENT, null)).reasonCode());
        assertEquals("INVALID_SCOPE_REQUEST", assertThrows(ConsentScopeEnforcementException.class, () ->
                service.enforceScope(activeConsent.consentId(), "accounts,,balances", validToken, "ix-empty-seg", 1L, VALID_TRACEPARENT, null)).reasonCode());
        assertEquals("INVALID_SCOPE_REQUEST", assertThrows(ConsentScopeEnforcementException.class, () ->
                service.enforceScope(activeConsent.consentId(), "accounts\nbalances", validToken, "ix-nl-scope", 1L, VALID_TRACEPARENT, null)).reasonCode());
        assertEquals("INVALID_SCOPE_REQUEST", assertThrows(ConsentScopeEnforcementException.class, () ->
                service.enforceScope(activeConsent.consentId(), "accounts $ne", validToken, "ix-inj-scope", 1L, VALID_TRACEPARENT, null)).reasonCode());
        assertEquals("INVALID_SCOPE_REQUEST", assertThrows(ConsentScopeEnforcementException.class, () ->
                service.enforceScope(activeConsent.consentId(), "accounts ".repeat(40), validToken, "ix-huge-scope", 1L, VALID_TRACEPARENT, null)).reasonCode());

        // 6. Foreign consent token rejected on getIdempotencyRecord
        ConsentTokenContext foreignTok = ConsentTokenContext.authenticated(
                "tpp-154-01", Set.of("accounts", "balances"), "consent-other-999", BASE_TIME.plusSeconds(600), true);
        assertEquals("TOKEN_CONSENT_MISMATCH", assertThrows(ConsentScopeEnforcementException.class, () ->
                service.getIdempotencyRecord(activeConsent.consentId(), "idem-1", foreignTok)).reasonCode());

        // ZERO repository reads and ZERO balance fetches occurred for all malformed/invalid requests above!
        assertEquals(0, repoReads.get());
        assertEquals(0, balanceFetches.get());

        // 7. Valid comma-delimited multi-scope normalizes cleanly and grants access (exactly 1 repo read)
        EnforceConsentScopeUseCase.EnforcedScopeResult granted = service.enforceScope(
                activeConsent.consentId(), "balances, accounts", validToken, "ix-comma-ok", 1L, VALID_TRACEPARENT, null);
        assertEquals(ConsentScopeEnforcementDecision.Outcome.GRANTED, granted.decision().outcome());
        assertEquals(1, repoReads.get());
        assertEquals(ConsentStatus.AUTHORISED, backingRepo.findById(activeConsent.consentId()).orElseThrow().status());
        assertTrue(service.verifyAuditIntegrity());
    }

    @Test
    void supportsPreflightValidationKillSwitchIoBudgetAndTwelveFactorConfig() throws IOException {
        // 1. Valid preflight for ENFORCE_SCOPE, ENFORCE_BALANCES, REVOKE_CONSENT with 0 repo reads
        ConsentInputValidationReport okScope = service.validateEnforcementInput(
                "ENFORCE_SCOPE", activeConsent.consentId(), "balances, accounts", null, 1L,
                validToken, "ix-pre-1", VALID_TRACEPARENT, "idem-pre-1");
        assertTrue(okScope.valid());
        assertEquals("accounts balances", okScope.normalizedScope());
        assertEquals("INPUT_VALID", okScope.primaryReasonCode());
        assertEquals(0, okScope.violationCount());

        ConsentInputValidationReport okBal = service.validateEnforcementInput(
                "ENFORCE_BALANCES", activeConsent.consentId(), null, "OPF-ACC-001", 1L,
                validToken, "ix-pre-2", VALID_TRACEPARENT, "idem-pre-2");
        assertTrue(okBal.valid());
        assertEquals("balances", okBal.normalizedScope());

        ConsentInputValidationReport okRev = service.validateEnforcementInput(
                "REVOKE_CONSENT", activeConsent.consentId(), null, null, 1L,
                validToken, "ix-pre-3", VALID_TRACEPARENT, null);
        assertTrue(okRev.valid());
        assertEquals("revoke", okRev.normalizedScope());

        // 2. Invalid preflight aggregates all violations with 0 repo reads
        ConsentInputValidationReport invalid = service.validateEnforcementInput(
                "ENFORCE_SCOPE", activeConsent.consentId(), "accounts,,accounts", null, -9L,
                validToken, "bad ix!", VALID_TRACEPARENT, "bad key!");
        assertFalse(invalid.valid());
        assertEquals(4, invalid.violationCount());
        assertEquals("INVALID_SCOPE_REQUEST", invalid.primaryReasonCode());
        assertEquals(0, repoReads.get());

        // 3. Unauthenticated & mismatched-consent tokens fail closed on preflight
        assertEquals("TOKEN_UNAUTHENTICATED", assertThrows(ConsentScopeEnforcementException.class, () ->
                service.validateEnforcementInput("ENFORCE_SCOPE", activeConsent.consentId(), "balances", null, 1L,
                        null, "ix-unauth", VALID_TRACEPARENT, null)).reasonCode());
        ConsentTokenContext mismatchTok = ConsentTokenContext.authenticated(
                "tpp-154-01", Set.of("balances"), "other-consent", BASE_TIME.plusSeconds(600), true);
        assertEquals("TOKEN_CONSENT_MISMATCH", assertThrows(ConsentScopeEnforcementException.class, () ->
                service.validateEnforcementInput("ENFORCE_SCOPE", activeConsent.consentId(), "balances", null, 1L,
                        mismatchTok, "ix-mis", VALID_TRACEPARENT, null)).reasonCode());

        // 4. Kill switch disabled -> preflight throws 503 ConsentInputValidationDisabledException, core enforcement still works
        ConsentInputValidationPolicy disabledPolicy = new ConsentInputValidationPolicy(
                false, 128, 128, 128, 256, 9, 128, true, false);
        ConsentScopeEnforcementService disabledService = new ConsentScopeEnforcementService(
                backingRepo, new InMemoryAispDataAdapter(), auditAdapter, observabilityAdapter, idempotencyAdapter,
                Clock.fixed(BASE_TIME, ZoneOffset.UTC), true, 50, 0.80d, 4, true, Duration.ofMinutes(30), false, disabledPolicy);
        assertThrows(ConsentInputValidationDisabledException.class, () ->
                disabledService.validateEnforcementInput("ENFORCE_SCOPE", activeConsent.consentId(), "balances", null, 1L,
                        validToken, "ix-ks", VALID_TRACEPARENT, null));
        assertEquals(ConsentScopeEnforcementDecision.Outcome.GRANTED,
                disabledService.enforceScope(activeConsent.consentId(), "balances", validToken, "ix-ks-ok", 1L, VALID_TRACEPARENT, null)
                        .decision().outcome());
        assertEquals("CONSENT_SCOPE_INSUFFICIENT", assertThrows(ConsentScopeEnforcementException.class, () ->
                disabledService.enforceScope(activeConsent.consentId(), "payments", validToken, "ix-ks-deny", 1L, VALID_TRACEPARENT, null))
                .reasonCode());

        // 5. Layer 1 I/O budget: 100 malformed rejections = 0 repo reads, < 500 ms, 0 filesystem scans
        long startNanos = System.nanoTime();
        for (int i = 0; i < 100; i++) {
            assertThrows(ConsentScopeEnforcementException.class, () ->
                    service.enforceAndReadBalances(activeConsent.consentId(), "../bad", validToken, "ix-io", 1L, VALID_TRACEPARENT, null));
        }
        long elapsedMs = (System.nanoTime() - startNanos) / 1_000_000L;
        assertEquals(0, repoReads.get());
        assertEquals(0, balanceFetches.get());
        assertTrue(elapsedMs <= 500L, "Validation burst exceeded 500 ms budget: " + elapsedMs + " ms");

        for (String rel : List.of(
                "src/main/java/com/xbank/opf/party/domain/model/ConsentInputValidator.java",
                "src/main/java/com/xbank/opf/party/domain/model/ConsentInputValidationPolicy.java",
                "src/main/java/com/xbank/opf/party/application/service/ConsentScopeEnforcementService.java",
                "src/main/java/com/xbank/opf/party/infrastructure/adapter/in/web/ConsentScopeEnforcementController.java"
        )) {
            String src = Files.readString(Path.of(rel), StandardCharsets.UTF_8);
            assertFalse(src.contains("Files.walk"));
            assertFalse(src.contains("Files.list"));
            assertFalse(src.contains("java.io.File"));
        }

        // 6. Twelve-Factor config validation for opf.consent-input-validation.*
        new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(ValidationAutoConfiguration.class))
                .withUserConfiguration(PropsConfig.class)
                .withPropertyValues(
                        "opf.consent-input-validation.max-consent-id-length=4",
                        "opf.consent-input-validation.max-scope-tokens=0"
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
                        "opf.consent-input-validation.enabled=true",
                        "opf.consent-input-validation.max-consent-id-length=96",
                        "opf.consent-input-validation.max-account-id-length=96",
                        "opf.consent-input-validation.max-interaction-id-length=96",
                        "opf.consent-input-validation.max-scope-length=192",
                        "opf.consent-input-validation.max-scope-tokens=6",
                        "opf.consent-input-validation.max-idempotency-key-length=96",
                        "opf.consent-input-validation.reject-duplicate-scopes=true",
                        "opf.consent-input-validation.strict-traceparent=true"
                )
                .run(ctx -> {
                    assertNull(ctx.getStartupFailure());
                    PartyModuleProperties props = ctx.getBean(PartyModuleProperties.class);
                    PartyModuleProperties.ConsentInputValidation cfg = props.getConsentInputValidation();
                    assertTrue(cfg.isEnabled());
                    assertEquals(96, cfg.getMaxConsentIdLength());
                    assertEquals(96, cfg.getMaxAccountIdLength());
                    assertEquals(96, cfg.getMaxInteractionIdLength());
                    assertEquals(192, cfg.getMaxScopeLength());
                    assertEquals(6, cfg.getMaxScopeTokens());
                    assertEquals(96, cfg.getMaxIdempotencyKeyLength());
                    assertTrue(cfg.isRejectDuplicateScopes());
                    assertTrue(cfg.isStrictTraceparent());

                    PartyCapacityConfig capacityConfig = new PartyCapacityConfig();
                    ConsentScopeIdempotencyPort idemPort = capacityConfig.consentScopeIdempotencyPort(props);
                    EnforceConsentScopeUseCase wired = capacityConfig.enforceConsentScopeUseCase(
                            backingRepo,
                            new InMemoryAispDataAdapter(),
                            auditAdapter,
                            new InMemoryConsentScopeObservabilityAdapter(),
                            idemPort,
                            props
                    );
                    assertEquals(ConsentObservabilitySnapshot.HEALTH_HEALTHY,
                            wired.getObservabilityDiagnostics().healthStatus());
                    ConsentInputValidationReport wiredReport = wired.validateEnforcementInput(
                            "ENFORCE_SCOPE", activeConsent.consentId(), "balances", null, 1L,
                            validToken, "ix-wired-1", "malformed-tp", null);
                    assertFalse(wiredReport.valid());
                    assertEquals("INVALID_TRACEPARENT", wiredReport.primaryReasonCode());
                });
    }

    @Configuration
    @EnableConfigurationProperties(PartyModuleProperties.class)
    static class PropsConfig {
    }
}
