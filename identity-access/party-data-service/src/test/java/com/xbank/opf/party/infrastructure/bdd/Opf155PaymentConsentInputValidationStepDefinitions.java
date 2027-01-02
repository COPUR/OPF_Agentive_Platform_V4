package com.xbank.opf.party.infrastructure.bdd;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.xbank.opf.party.application.service.ConsentManagementService;
import com.xbank.opf.party.application.service.PaymentInitiationConsentBindingService;
import com.xbank.opf.party.domain.model.Consent;
import com.xbank.opf.party.domain.model.PaymentBindingFailureCategory;
import com.xbank.opf.party.domain.model.PaymentConsentBindingException;
import com.xbank.opf.party.domain.model.PaymentInitiationBindingRequest;
import com.xbank.opf.party.domain.model.PaymentInitiationReceipt;
import com.xbank.opf.party.domain.model.PaymentInputValidationDisabledException;
import com.xbank.opf.party.domain.model.PaymentInputValidationPolicy;
import com.xbank.opf.party.domain.model.PaymentInputValidationReport;
import com.xbank.opf.party.domain.model.PaymentInputViolation;
import com.xbank.opf.party.domain.port.out.ConsentRepositoryPort;
import com.xbank.opf.party.domain.port.out.PaymentInitiationBindingPort;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryConsentRepository;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryPaymentConsentBindingAuditAdapter;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryPaymentInitiationBindingAdapter;
import com.xbank.opf.party.infrastructure.adapter.out.telemetry.InMemoryPaymentBindingObservabilityAdapter;
import io.cucumber.java.en.Given;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;

/**
 * Domain-specific executable Cucumber step definitions for OPF-155 payment initiation consent binding
 * input validation: ISO 13616 / Mod-97 IBAN, ISO 4217 currency allowlist, amount bounds & scale,
 * identifier/header hygiene, preflight violation aggregation, Layer 3 kill switch, and Layer 1 I/O budgets.
 */
public class Opf155PaymentConsentInputValidationStepDefinitions {

    private static final String VALID_TRACEPARENT = "00-7cf92f3577b34da6a3ce929d0e0e4799-00f067aa0ba902c8-01";
    private static final String VALID_IBAN = "AE070331234567890123456";

    private Instant baseTime;
    private InMemoryConsentRepository backingRepo;
    private ConsentManagementService consentService;
    private InMemoryPaymentInitiationBindingAdapter backingBindingAdapter;
    private InMemoryPaymentConsentBindingAuditAdapter auditAdapter;
    private InMemoryPaymentBindingObservabilityAdapter observabilityAdapter;
    private AtomicInteger repoReads;
    private AtomicInteger bindingWrites;
    private PaymentInitiationConsentBindingService bindingService;
    private Consent activeConsent;

    private PaymentConsentBindingException badIbanEx;
    private PaymentConsentBindingException badCurrencyEx;
    private PaymentConsentBindingException badScaleEx;
    private PaymentConsentBindingException overLimitEx;
    private PaymentConsentBindingException hugeExponentEx;

    private PaymentConsentBindingException badConsentIdEx;
    private PaymentConsentBindingException badIdemKeyEx;
    private PaymentConsentBindingException crlfInteractionEx;
    private PaymentConsentBindingException bearerInteractionEx;

    private PaymentInputValidationReport multiDefectReport;
    private PaymentInputValidationDisabledException disabledPreflightEx;
    private PaymentConsentBindingException disabledReplayEx;

    private int ioMalformedRepoReads;
    private long ioElapsedMillis;

    @Given("an input-validated Open Finance payment binding service with max amount {bigdecimal} and allowed currencies {string}")
    public void givenInputValidatedPaymentService(BigDecimal maxAmount, String currenciesCsv) {
        Set<String> currencies = Arrays.stream(currenciesCsv.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .collect(Collectors.toSet());
        PaymentInputValidationPolicy policy = new PaymentInputValidationPolicy(
                true, 64, 64, 64, maxAmount, 2, true, currencies, false);
        initService(policy);
    }

    @Given("an input-validated Open Finance payment binding service with strict traceparent validation enabled")
    public void givenStrictTraceparentPaymentService() {
        PaymentInputValidationPolicy policy = new PaymentInputValidationPolicy(
                true, 128, 128, 128, new BigDecimal("1000000.00"), 2, true,
                PaymentInputValidationPolicy.DEFAULT_ALLOWED_CURRENCIES, true);
        initService(policy);
    }

    private void initService(PaymentInputValidationPolicy policy) {
        baseTime = Instant.now();
        Clock fixedClock = Clock.fixed(baseTime, ZoneOffset.UTC);
        backingRepo = new InMemoryConsentRepository();
        consentService = new ConsentManagementService(backingRepo, 30L);
        backingBindingAdapter = new InMemoryPaymentInitiationBindingAdapter();
        auditAdapter = new InMemoryPaymentConsentBindingAuditAdapter();
        observabilityAdapter = new InMemoryPaymentBindingObservabilityAdapter();
        repoReads = new AtomicInteger();
        bindingWrites = new AtomicInteger();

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
        PaymentInitiationBindingPort countingBinding = new PaymentInitiationBindingPort() {
            @Override
            public BindResult bindAtomically(PaymentInitiationReceipt candidate) {
                bindingWrites.incrementAndGet();
                return backingBindingAdapter.bindAtomically(candidate);
            }

            @Override
            public Optional<PaymentInitiationReceipt> findByConsentId(String consentId) {
                return backingBindingAdapter.findByConsentId(consentId);
            }

            @Override
            public Optional<PaymentInitiationReceipt> findByIdempotencyKey(String clientId, String idempotencyKey) {
                return backingBindingAdapter.findByIdempotencyKey(clientId, idempotencyKey);
            }
        };

        activeConsent = consentService.authorizeConsent(
                consentService.createConsent("payments", Duration.ofHours(2)).consentId());
        repoReads.set(0);
        bindingWrites.set(0);

        bindingService = new PaymentInitiationConsentBindingService(
                countingRepo,
                countingBinding,
                auditAdapter,
                observabilityAdapter,
                fixedClock,
                true,
                50,
                0.95d,
                4,
                policy
        );
    }

    @When("payment requests with bad IBAN checksum, unsupported currency, 3-decimal amount, over-limit amount, and huge-exponent amount are submitted")
    public void whenMalformedIbanCurrencyAmountSubmitted() {
        try {
            bindingService.initiatePayment(new PaymentInitiationBindingRequest(
                    activeConsent.consentId(), "idem-155-1", "AE980331234567890123456",
                    new BigDecimal("100.00"), "AED", "tpp-155", activeConsent.consentId(), "ix-1", VALID_TRACEPARENT));
        } catch (PaymentConsentBindingException ex) {
            badIbanEx = ex;
        }
        try {
            bindingService.initiatePayment(new PaymentInitiationBindingRequest(
                    activeConsent.consentId(), "idem-155-2", VALID_IBAN,
                    new BigDecimal("100.00"), "ZZZ", "tpp-155", activeConsent.consentId(), "ix-2", VALID_TRACEPARENT));
        } catch (PaymentConsentBindingException ex) {
            badCurrencyEx = ex;
        }
        try {
            bindingService.initiatePayment(new PaymentInitiationBindingRequest(
                    activeConsent.consentId(), "idem-155-3", VALID_IBAN,
                    new BigDecimal("100.125"), "AED", "tpp-155", activeConsent.consentId(), "ix-3", VALID_TRACEPARENT));
        } catch (PaymentConsentBindingException ex) {
            badScaleEx = ex;
        }
        try {
            bindingService.initiatePayment(new PaymentInitiationBindingRequest(
                    activeConsent.consentId(), "idem-155-4", VALID_IBAN,
                    new BigDecimal("50000.01"), "AED", "tpp-155", activeConsent.consentId(), "ix-4", VALID_TRACEPARENT));
        } catch (PaymentConsentBindingException ex) {
            overLimitEx = ex;
        }
        try {
            bindingService.initiatePayment(new PaymentInitiationBindingRequest(
                    activeConsent.consentId(), "idem-155-5", VALID_IBAN,
                    new BigDecimal("1E50000"), "AED", "tpp-155", activeConsent.consentId(), "ix-5", VALID_TRACEPARENT));
        } catch (PaymentConsentBindingException ex) {
            hugeExponentEx = ex;
        }
    }

    @Then("each malformed payment payload fails closed with explicit validation codes, zero repository reads, zero binding writes, and verified SHA-256 audit integrity")
    public void thenMalformedPaymentPayloadsFailClosedWithZeroIo() {
        assertNotNull(badIbanEx);
        assertEquals("INVALID_CREDITOR_ACCOUNT", badIbanEx.reasonCode());
        assertEquals(PaymentBindingFailureCategory.VALIDATION_FAILURE, badIbanEx.failureCategory());

        assertNotNull(badCurrencyEx);
        assertEquals("INVALID_CURRENCY", badCurrencyEx.reasonCode());

        assertNotNull(badScaleEx);
        assertEquals("INVALID_PAYMENT_AMOUNT", badScaleEx.reasonCode());

        assertNotNull(overLimitEx);
        assertEquals("INVALID_PAYMENT_AMOUNT", overLimitEx.reasonCode());

        assertNotNull(hugeExponentEx);
        assertEquals("INVALID_PAYMENT_AMOUNT", hugeExponentEx.reasonCode());

        assertEquals(0, repoReads.get(), "Malformed payloads must fail closed before repository lookup");
        assertEquals(0, bindingWrites.get(), "Malformed payloads must never touch binding store");
        assertTrue(bindingService.verifyAuditIntegrity());
    }

    @When("payment requests with path-traversal consent ID, unsafe Idempotency-Key, CRLF interaction ID, and bearer-leaking interaction ID are submitted")
    public void whenMalformedPaymentIdentifiersAndHeadersSubmitted() {
        try {
            bindingService.initiatePayment(new PaymentInitiationBindingRequest(
                    "../etc/passwd", "idem-155-h1", VALID_IBAN,
                    new BigDecimal("100.00"), "AED", "tpp-155", "../etc/passwd", "ix-h1", VALID_TRACEPARENT));
        } catch (PaymentConsentBindingException ex) {
            badConsentIdEx = ex;
        }
        try {
            bindingService.initiatePayment(new PaymentInitiationBindingRequest(
                    activeConsent.consentId(), "bad key with spaces", VALID_IBAN,
                    new BigDecimal("100.00"), "AED", "tpp-155", activeConsent.consentId(), "ix-h2", VALID_TRACEPARENT));
        } catch (PaymentConsentBindingException ex) {
            badIdemKeyEx = ex;
        }
        try {
            bindingService.initiatePayment(new PaymentInitiationBindingRequest(
                    activeConsent.consentId(), "idem-155-h3", VALID_IBAN,
                    new BigDecimal("100.00"), "AED", "tpp-155", activeConsent.consentId(), "ix\r\nInject: 1", VALID_TRACEPARENT));
        } catch (PaymentConsentBindingException ex) {
            crlfInteractionEx = ex;
        }
        try {
            bindingService.initiatePayment(new PaymentInitiationBindingRequest(
                    activeConsent.consentId(), "idem-155-h4", VALID_IBAN,
                    new BigDecimal("100.00"), "AED", "tpp-155", activeConsent.consentId(), "Bearer eyJpayload.sig", VALID_TRACEPARENT));
        } catch (PaymentConsentBindingException ex) {
            bearerInteractionEx = ex;
        }
    }

    @Then("each malformed payment header or identifier fails closed with explicit validation codes, zero repository reads, and verified SHA-256 audit integrity")
    public void thenMalformedPaymentIdentifiersFailClosedWithZeroIo() {
        assertNotNull(badConsentIdEx);
        assertEquals("INVALID_CONSENT_ID", badConsentIdEx.reasonCode());
        assertNotNull(badIdemKeyEx);
        assertEquals("INVALID_IDEMPOTENCY_KEY", badIdemKeyEx.reasonCode());
        assertNotNull(crlfInteractionEx);
        assertEquals("INVALID_INTERACTION_ID", crlfInteractionEx.reasonCode());
        assertNotNull(bearerInteractionEx);
        assertEquals("INVALID_INTERACTION_ID", bearerInteractionEx.reasonCode());

        assertEquals(0, repoReads.get());
        assertEquals(0, bindingWrites.get());
        assertTrue(bindingService.verifyAuditIntegrity());
    }

    @When("a multi-defect payment preflight request is evaluated and then the input validation kill switch is turned off")
    public void whenPaymentPreflightAndKillSwitchEvaluated() {
        multiDefectReport = bindingService.validatePaymentInput(new PaymentInitiationBindingRequest(
                activeConsent.consentId(),
                "bad key!",
                "INVALID_IBAN",
                new BigDecimal("9999999.999"),
                "999",
                "tpp-155",
                activeConsent.consentId(),
                "bad\r\nix",
                "not-a-w3c-traceparent"
        ));

        PaymentInputValidationPolicy disabledPolicy = new PaymentInputValidationPolicy(
                false, 128, 128, 128, new BigDecimal("1000000.00"), 2, true,
                PaymentInputValidationPolicy.DEFAULT_ALLOWED_CURRENCIES, false);
        PaymentInitiationConsentBindingService disabledService = new PaymentInitiationConsentBindingService(
                backingRepo,
                backingBindingAdapter,
                auditAdapter,
                observabilityAdapter,
                Clock.fixed(baseTime, ZoneOffset.UTC),
                true,
                50,
                0.95d,
                4,
                disabledPolicy
        );
        try {
            disabledService.validatePaymentInput(new PaymentInitiationBindingRequest(
                    activeConsent.consentId(), "idem-ks-1", VALID_IBAN,
                    new BigDecimal("50.00"), "AED", "tpp-155", activeConsent.consentId(), "ix-ks-1", VALID_TRACEPARENT));
        } catch (PaymentInputValidationDisabledException ex) {
            disabledPreflightEx = ex;
        }

        // Core single-use replay protection stays fail-closed even when kill switch is off
        disabledService.initiatePayment(new PaymentInitiationBindingRequest(
                activeConsent.consentId(), "idem-ks-bind", VALID_IBAN,
                new BigDecimal("50.00"), "AED", "tpp-155", activeConsent.consentId(), "ix-ks-2", VALID_TRACEPARENT));
        try {
            disabledService.initiatePayment(new PaymentInitiationBindingRequest(
                    activeConsent.consentId(), "idem-ks-replay", VALID_IBAN,
                    new BigDecimal("50.00"), "AED", "tpp-155", activeConsent.consentId(), "ix-ks-3", VALID_TRACEPARENT));
        } catch (PaymentConsentBindingException ex) {
            disabledReplayEx = ex;
        }
    }

    @Then("payment preflight reports all violations atomically with zero repository reads, and disabling the kill switch returns 503 on preflight while single-use replay protection stays fail-closed")
    public void thenPaymentPreflightAndKillSwitchHold() {
        assertNotNull(multiDefectReport);
        assertFalse(multiDefectReport.valid());
        assertEquals(6, multiDefectReport.violationCount());
        List<String> codes = multiDefectReport.violations().stream().map(PaymentInputViolation::code).toList();
        assertTrue(codes.contains("INVALID_IDEMPOTENCY_KEY"));
        assertTrue(codes.contains("INVALID_CREDITOR_ACCOUNT"));
        assertTrue(codes.contains("INVALID_PAYMENT_AMOUNT"));
        assertTrue(codes.contains("INVALID_CURRENCY"));
        assertTrue(codes.contains("INVALID_INTERACTION_ID"));
        assertTrue(codes.contains("INVALID_TRACEPARENT"));
        assertEquals(0, repoReads.get());

        assertNotNull(disabledPreflightEx);
        assertEquals("PAYMENT_INPUT_VALIDATION_DISABLED", disabledPreflightEx.reasonCode());
        assertNotNull(disabledReplayEx);
        assertEquals("CONSENT_ALREADY_CONSUMED", disabledReplayEx.reasonCode());
        assertTrue(bindingService.verifyAuditIntegrity());
    }

    @When("{int} malformed payment requests and {int} valid idempotent payment requests execute under the bounded repository IO probe")
    public void whenPaymentMalformedAndValidBurstExecutes(int malformedCount, int validCount) {
        long startNanos = System.nanoTime();
        for (int i = 0; i < malformedCount; i++) {
            try {
                bindingService.initiatePayment(new PaymentInitiationBindingRequest(
                        activeConsent.consentId(), "idem-mal-" + i, "AE980331234567890123456",
                        new BigDecimal("100.00"), "AED", "tpp-155", activeConsent.consentId(), "ix-m-" + i, VALID_TRACEPARENT));
            } catch (PaymentConsentBindingException ex) {
                assertEquals("INVALID_CREDITOR_ACCOUNT", ex.reasonCode());
            }
        }
        ioMalformedRepoReads = repoReads.get();

        for (int i = 0; i < validCount; i++) {
            PaymentInitiationReceipt r = bindingService.initiatePayment(new PaymentInitiationBindingRequest(
                    activeConsent.consentId(), "idem-io-ok", VALID_IBAN,
                    new BigDecimal("100.00"), "AED", "tpp-155", activeConsent.consentId(), "ix-ok-" + i, VALID_TRACEPARENT));
            assertEquals("INITIATED", r.status());
        }
        ioElapsedMillis = (System.nanoTime() - startNanos) / 1_000_000L;
    }

    @Then("malformed payment requests trigger {int} repository reads, total repository reads stay at most {int} with zero filesystem scans, and burst completes within {long} ms")
    public void thenPaymentIoBudgetAndZeroFilesystemScansHold(int expectedMalformedReads, int maxTotalReads, long maxLatencyMs)
            throws IOException {
        assertEquals(expectedMalformedReads, ioMalformedRepoReads);
        assertTrue(repoReads.get() <= maxTotalReads,
                "Expected <= " + maxTotalReads + " repo reads, got " + repoReads.get());
        assertTrue(ioElapsedMillis <= maxLatencyMs,
                "Expected burst <= " + maxLatencyMs + " ms, got " + ioElapsedMillis + " ms");

        for (String rel : List.of(
                "src/main/java/com/xbank/opf/party/domain/model/PaymentInputValidator.java",
                "src/main/java/com/xbank/opf/party/application/service/PaymentInitiationConsentBindingService.java",
                "src/main/java/com/xbank/opf/party/infrastructure/adapter/in/web/PaymentInitiationBindingController.java"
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
