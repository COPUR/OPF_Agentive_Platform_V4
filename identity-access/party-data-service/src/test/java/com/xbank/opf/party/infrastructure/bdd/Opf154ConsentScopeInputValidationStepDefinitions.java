package com.xbank.opf.party.infrastructure.bdd;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.xbank.opf.party.application.port.in.EnforceConsentScopeUseCase;
import com.xbank.opf.party.application.service.ConsentManagementService;
import com.xbank.opf.party.application.service.ConsentScopeEnforcementService;
import com.xbank.opf.party.domain.model.AispAccount;
import com.xbank.opf.party.domain.model.AispBalance;
import com.xbank.opf.party.domain.model.AispTransaction;
import com.xbank.opf.party.domain.model.Consent;
import com.xbank.opf.party.domain.model.ConsentEnforcementFailureCategory;
import com.xbank.opf.party.domain.model.ConsentInputValidationDisabledException;
import com.xbank.opf.party.domain.model.ConsentInputValidationPolicy;
import com.xbank.opf.party.domain.model.ConsentInputValidationReport;
import com.xbank.opf.party.domain.model.ConsentInputViolation;
import com.xbank.opf.party.domain.model.ConsentScopeEnforcementDecision;
import com.xbank.opf.party.domain.model.ConsentScopeEnforcementException;
import com.xbank.opf.party.domain.model.ConsentTokenContext;
import com.xbank.opf.party.domain.port.out.AispDataPort;
import com.xbank.opf.party.domain.port.out.ConsentRepositoryPort;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryAispDataAdapter;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryConsentRepository;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryConsentScopeAuditAdapter;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryConsentScopeIdempotencyAdapter;
import com.xbank.opf.party.infrastructure.adapter.out.telemetry.InMemoryConsentScopeObservabilityAdapter;
import io.cucumber.java.en.Given;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;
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

/**
 * Domain-specific executable Cucumber step definitions for OPF-154 consent scope input validation,
 * header hygiene, scope & version validation, preflight violation aggregation, Layer 3 kill switch,
 * and Layer 1 zero-I/O rejection budgets.
 */
public class Opf154ConsentScopeInputValidationStepDefinitions {

    private static final String VALID_TRACEPARENT = "00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01";

    private Instant baseTime;
    private InMemoryConsentRepository backingRepo;
    private ConsentManagementService consentService;
    private InMemoryConsentScopeAuditAdapter auditAdapter;
    private InMemoryConsentScopeObservabilityAdapter observabilityAdapter;
    private InMemoryConsentScopeIdempotencyAdapter idempotencyAdapter;
    private AtomicInteger repoReads;
    private AtomicInteger balanceFetches;
    private ConsentScopeEnforcementService enforcementService;
    private Consent activeConsent;
    private ConsentTokenContext validToken;

    private ConsentScopeEnforcementException badConsentIdEx;
    private ConsentScopeEnforcementException badAccountIdEx;
    private ConsentScopeEnforcementException crlfInteractionEx;
    private ConsentScopeEnforcementException bearerInteractionEx;

    private ConsentScopeEnforcementException oversizedScopeEx;
    private ConsentScopeEnforcementException duplicateScopeEx;
    private ConsentScopeEnforcementException emptyCommaScopeEx;
    private ConsentScopeEnforcementException negativeVersionEx;
    private EnforceConsentScopeUseCase.EnforcedScopeResult commaNormalizedResult;

    private ConsentInputValidationReport multiDefectReport;
    private ConsentInputValidationDisabledException disabledPreflightEx;
    private ConsentScopeEnforcementException disabledCoreOverreachEx;

    private int ioMalformedRepoReads;
    private long ioElapsedMillis;

    @Given("an input-validated Open Finance consent service with max identifier length {int} and max scope tokens {int}")
    public void givenInputValidatedConsentService(int maxIdentifierLength, int maxScopeTokens) {
        ConsentInputValidationPolicy policy = new ConsentInputValidationPolicy(
                true,
                maxIdentifierLength,
                maxIdentifierLength,
                maxIdentifierLength,
                128,
                maxScopeTokens,
                128,
                true,
                false
        );
        initService(policy);
    }

    @Given("an input-validated Open Finance consent service with strict traceparent validation enabled")
    public void givenStrictTraceparentConsentService() {
        ConsentInputValidationPolicy policy = new ConsentInputValidationPolicy(
                true,
                128,
                128,
                128,
                256,
                9,
                128,
                true,
                true
        );
        initService(policy);
    }

    private void initService(ConsentInputValidationPolicy policy) {
        baseTime = Instant.now();
        Clock fixedClock = Clock.fixed(baseTime, ZoneOffset.UTC);
        backingRepo = new InMemoryConsentRepository();
        consentService = new ConsentManagementService(backingRepo, 30L);
        auditAdapter = new InMemoryConsentScopeAuditAdapter();
        observabilityAdapter = new InMemoryConsentScopeObservabilityAdapter();
        idempotencyAdapter = new InMemoryConsentScopeIdempotencyAdapter(128);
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
                consentService.createConsent("accounts balances", Duration.ofHours(2)).consentId());
        repoReads.set(0);
        balanceFetches.set(0);

        enforcementService = new ConsentScopeEnforcementService(
                countingRepo,
                countingAisp,
                auditAdapter,
                observabilityAdapter,
                idempotencyAdapter,
                fixedClock,
                true,
                50,
                0.95d,
                4,
                true,
                Duration.ofHours(1),
                false,
                policy
        );
        validToken = ConsentTokenContext.authenticated(
                "tpp-opf-154",
                Set.of("openfinance:accounts.read", "accounts", "balances", "payments"),
                activeConsent.consentId(),
                baseTime.plus(Duration.ofHours(4)),
                true
        );
    }

    @When("requests with path-traversal consent ID, injection account ID, CRLF interaction header, and bearer-leaking interaction header are submitted")
    public void whenMalformedIdentifierAndHeaderRequestsSubmitted() {
        ConsentTokenContext traversalTok = ConsentTokenContext.authenticated(
                "tpp-opf-154", Set.of("accounts", "balances"), "../etc/passwd", baseTime.plusSeconds(600), true);
        try {
            enforcementService.enforceScope("../etc/passwd", "balances", traversalTok, "ix-154-1", 1L, VALID_TRACEPARENT, null);
        } catch (ConsentScopeEnforcementException ex) {
            badConsentIdEx = ex;
        }
        try {
            enforcementService.enforceAndReadBalances(
                    activeConsent.consentId(), "OPF-ACC-001$ne", validToken, "ix-154-2", 1L, VALID_TRACEPARENT, null);
        } catch (ConsentScopeEnforcementException ex) {
            badAccountIdEx = ex;
        }
        try {
            enforcementService.enforceScope(
                    activeConsent.consentId(), "balances", validToken, "ix-ok\r\nSet-Cookie: bad=1", 1L, VALID_TRACEPARENT, null);
        } catch (ConsentScopeEnforcementException ex) {
            crlfInteractionEx = ex;
        }
        try {
            enforcementService.enforceScope(
                    activeConsent.consentId(), "balances", validToken, "Bearer eyJhbGciOiJIUzI1NiJ9.payload", 1L, VALID_TRACEPARENT, null);
        } catch (ConsentScopeEnforcementException ex) {
            bearerInteractionEx = ex;
        }
    }

    @Then("each malformed input fails closed with explicit validation codes, zero repository reads, zero balance fetches, and verified SHA-256 audit integrity")
    public void thenMalformedIdentifiersAndHeadersFailClosedWithZeroIo() {
        assertNotNull(badConsentIdEx);
        assertEquals("INVALID_CONSENT_ID", badConsentIdEx.reasonCode());
        assertEquals(ConsentEnforcementFailureCategory.VALIDATION_FAILURE, badConsentIdEx.failureCategory());

        assertNotNull(badAccountIdEx);
        assertEquals("INVALID_ACCOUNT_ID", badAccountIdEx.reasonCode());
        assertEquals(ConsentEnforcementFailureCategory.VALIDATION_FAILURE, badAccountIdEx.failureCategory());

        assertNotNull(crlfInteractionEx);
        assertEquals("INVALID_INTERACTION_ID", crlfInteractionEx.reasonCode());
        assertEquals(ConsentEnforcementFailureCategory.VALIDATION_FAILURE, crlfInteractionEx.failureCategory());

        assertNotNull(bearerInteractionEx);
        assertEquals("INVALID_INTERACTION_ID", bearerInteractionEx.reasonCode());
        assertEquals(ConsentEnforcementFailureCategory.VALIDATION_FAILURE, bearerInteractionEx.failureCategory());

        assertEquals(0, repoReads.get(), "Malformed inputs must fail closed before repository reads");
        assertEquals(0, balanceFetches.get(), "Malformed inputs must fail closed before balance fetches");
        assertTrue(enforcementService.verifyAuditIntegrity());
    }

    @When("oversized scopes, duplicate scopes, empty comma delimiters, negative expected versions, and valid comma-delimited scopes are evaluated")
    public void whenMalformedScopesNegativeVersionsAndValidCommaScopesEvaluated() {
        try {
            enforcementService.enforceScope(
                    activeConsent.consentId(), "accounts ".repeat(20), validToken, "ix-154-ov", 1L, VALID_TRACEPARENT, null);
        } catch (ConsentScopeEnforcementException ex) {
            oversizedScopeEx = ex;
        }
        try {
            enforcementService.enforceScope(
                    activeConsent.consentId(), "balances BALANCES", validToken, "ix-154-dup", 1L, VALID_TRACEPARENT, null);
        } catch (ConsentScopeEnforcementException ex) {
            duplicateScopeEx = ex;
        }
        try {
            enforcementService.enforceScope(
                    activeConsent.consentId(), "accounts,,balances", validToken, "ix-154-comma", 1L, VALID_TRACEPARENT, null);
        } catch (ConsentScopeEnforcementException ex) {
            emptyCommaScopeEx = ex;
        }
        try {
            enforcementService.enforceScope(
                    activeConsent.consentId(), "balances", validToken, "ix-154-negv", -1L, VALID_TRACEPARENT, null);
        } catch (ConsentScopeEnforcementException ex) {
            negativeVersionEx = ex;
        }
        assertEquals(0, repoReads.get(), "All malformed scopes and negative versions must reject before any repo read");

        commaNormalizedResult = enforcementService.enforceScope(
                activeConsent.consentId(), "balances, accounts", validToken, "ix-154-ok", 1L, VALID_TRACEPARENT, null);
    }

    @Then("every malformed scope or negative version fails closed with zero repository reads while the valid comma-delimited scope normalizes and grants access")
    public void thenScopesAndVersionsValidatedCorrectly() {
        assertNotNull(oversizedScopeEx);
        assertEquals("INVALID_SCOPE_REQUEST", oversizedScopeEx.reasonCode());
        assertNotNull(duplicateScopeEx);
        assertEquals("INVALID_SCOPE_REQUEST", duplicateScopeEx.reasonCode());
        assertNotNull(emptyCommaScopeEx);
        assertEquals("INVALID_SCOPE_REQUEST", emptyCommaScopeEx.reasonCode());
        assertNotNull(negativeVersionEx);
        assertEquals("INVALID_EXPECTED_VERSION", negativeVersionEx.reasonCode());
        assertEquals(ConsentEnforcementFailureCategory.VALIDATION_FAILURE, negativeVersionEx.failureCategory());

        assertNotNull(commaNormalizedResult);
        assertEquals(ConsentScopeEnforcementDecision.Outcome.GRANTED, commaNormalizedResult.decision().outcome());
        assertEquals(1, repoReads.get(), "Only the single valid comma-delimited scope call should touch the repo");
        assertTrue(enforcementService.verifyAuditIntegrity());
    }

    @When("a multi-defect preflight payload is evaluated and then the input validation kill switch is turned off")
    public void whenPreflightAndKillSwitchEvaluated() {
        multiDefectReport = enforcementService.validateEnforcementInput(
                "ENFORCE_BALANCES",
                activeConsent.consentId(),
                null,
                "../bad-acct",
                -5L,
                validToken,
                "bad\r\nix",
                "not-a-w3c-traceparent",
                "bad key with spaces"
        );

        ConsentInputValidationPolicy disabledPolicy = new ConsentInputValidationPolicy(
                false, 128, 128, 128, 256, 9, 128, true, false);
        ConsentScopeEnforcementService disabledService = new ConsentScopeEnforcementService(
                backingRepo,
                new InMemoryAispDataAdapter(),
                auditAdapter,
                observabilityAdapter,
                idempotencyAdapter,
                Clock.fixed(baseTime, ZoneOffset.UTC),
                true,
                50,
                0.95d,
                4,
                true,
                Duration.ofHours(1),
                false,
                disabledPolicy
        );
        try {
            disabledService.validateEnforcementInput(
                    "ENFORCE_SCOPE", activeConsent.consentId(), "balances", null, 1L,
                    validToken, "ix-154-ks", VALID_TRACEPARENT, null);
        } catch (ConsentInputValidationDisabledException ex) {
            disabledPreflightEx = ex;
        }
        try {
            disabledService.enforceScope(
                    activeConsent.consentId(), "payments", validToken, "ix-154-core", 1L, VALID_TRACEPARENT, null);
        } catch (ConsentScopeEnforcementException ex) {
            disabledCoreOverreachEx = ex;
        }
    }

    @Then("preflight reports all field violations atomically with zero repository reads, and disabling the kill switch returns 503 on preflight while core consent scope enforcement stays fail-closed")
    public void thenPreflightAndKillSwitchHold() {
        assertNotNull(multiDefectReport);
        assertFalse(multiDefectReport.valid());
        assertEquals(5, multiDefectReport.violationCount());
        List<String> codes = multiDefectReport.violations().stream().map(ConsentInputViolation::code).toList();
        assertTrue(codes.contains("INVALID_ACCOUNT_ID"));
        assertTrue(codes.contains("INVALID_EXPECTED_VERSION"));
        assertTrue(codes.contains("INVALID_INTERACTION_ID"));
        assertTrue(codes.contains("INVALID_TRACEPARENT"));
        assertTrue(codes.contains("INVALID_IDEMPOTENCY_KEY"));
        assertEquals(0, repoReads.get(), "Preflight validation must perform zero repository reads");

        assertNotNull(disabledPreflightEx);
        assertEquals("CONSENT_INPUT_VALIDATION_DISABLED", disabledPreflightEx.reasonCode());
        assertNotNull(disabledCoreOverreachEx);
        assertEquals("CONSENT_SCOPE_INSUFFICIENT", disabledCoreOverreachEx.reasonCode());
        assertTrue(enforcementService.verifyAuditIntegrity());
    }

    @When("{int} malformed inputs and {int} valid scope enforcement requests execute under the bounded repository IO probe")
    public void whenMalformedAndValidBurstExecutesUnderIoProbe(int malformedCount, int validCount) {
        long startNanos = System.nanoTime();
        for (int i = 0; i < malformedCount; i++) {
            try {
                enforcementService.enforceScope(
                        activeConsent.consentId(),
                        "balances balances",
                        validToken,
                        "ix-154-mal-" + i,
                        1L,
                        VALID_TRACEPARENT,
                        null
                );
            } catch (ConsentScopeEnforcementException ex) {
                assertEquals("INVALID_SCOPE_REQUEST", ex.reasonCode());
            }
        }
        ioMalformedRepoReads = repoReads.get();

        for (int i = 0; i < validCount; i++) {
            EnforceConsentScopeUseCase.EnforcedScopeResult res = enforcementService.enforceScope(
                    activeConsent.consentId(),
                    "balances",
                    validToken,
                    "ix-154-ok-" + i,
                    1L,
                    VALID_TRACEPARENT,
                    null
            );
            assertEquals(ConsentScopeEnforcementDecision.Outcome.GRANTED, res.decision().outcome());
        }
        ioElapsedMillis = (System.nanoTime() - startNanos) / 1_000_000L;
    }

    @Then("malformed inputs trigger {int} repository reads, total repository reads stay at most {int} with zero filesystem scans, and burst completes within {long} ms")
    public void thenIoBudgetAndZeroFilesystemScansHold(int expectedMalformedReads, int maxTotalReads, long maxLatencyMs)
            throws IOException {
        assertEquals(expectedMalformedReads, ioMalformedRepoReads);
        assertTrue(repoReads.get() <= maxTotalReads,
                "Expected <= " + maxTotalReads + " total repo reads, got " + repoReads.get());
        assertTrue(ioElapsedMillis <= maxLatencyMs,
                "Expected burst <= " + maxLatencyMs + " ms, got " + ioElapsedMillis + " ms");

        for (String rel : List.of(
                "src/main/java/com/xbank/opf/party/domain/model/ConsentInputValidator.java",
                "src/main/java/com/xbank/opf/party/application/service/ConsentScopeEnforcementService.java",
                "src/main/java/com/xbank/opf/party/infrastructure/adapter/in/web/ConsentScopeEnforcementController.java"
        )) {
            Path srcPath = Path.of(rel);
            assertTrue(Files.isRegularFile(srcPath), "Missing source file: " + rel);
            String body = Files.readString(srcPath, StandardCharsets.UTF_8);
            assertFalse(body.contains("Files.walk"), rel + " must not contain Files.walk");
            assertFalse(body.contains("Files.list"), rel + " must not contain Files.list");
            assertFalse(body.contains("java.io.File"), rel + " must not contain java.io.File");
        }
    }
}
