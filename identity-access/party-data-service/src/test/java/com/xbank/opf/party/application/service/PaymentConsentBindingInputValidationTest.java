package com.xbank.opf.party.application.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.xbank.opf.party.application.port.in.BindPaymentInitiationConsentUseCase;
import com.xbank.opf.party.domain.model.Consent;
import com.xbank.opf.party.domain.model.PaymentBindingFailureCategory;
import com.xbank.opf.party.domain.model.PaymentBindingObservabilitySnapshot;
import com.xbank.opf.party.domain.model.PaymentConsentBindingException;
import com.xbank.opf.party.domain.model.PaymentInitiationBindingRequest;
import com.xbank.opf.party.domain.model.PaymentInitiationReceipt;
import com.xbank.opf.party.domain.model.PaymentInputValidationDisabledException;
import com.xbank.opf.party.domain.model.PaymentInputValidationPolicy;
import com.xbank.opf.party.domain.model.PaymentInputValidationReport;
import com.xbank.opf.party.domain.model.PaymentInputValidator;
import com.xbank.opf.party.domain.model.PaymentInputViolation;
import com.xbank.opf.party.domain.port.out.ConsentRepositoryPort;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryConsentRepository;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryPaymentConsentBindingAuditAdapter;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryPaymentInitiationBindingAdapter;
import com.xbank.opf.party.infrastructure.adapter.out.telemetry.InMemoryPaymentBindingObservabilityAdapter;
import com.xbank.opf.party.infrastructure.config.PartyCapacityConfig;
import com.xbank.opf.party.infrastructure.config.PartyModuleProperties;
import java.io.IOException;
import java.math.BigDecimal;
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
 * Unit, domain, boundary, kill-switch, Twelve-Factor config, and Layer 1 I/O budget tests for OPF-155.
 */
class PaymentConsentBindingInputValidationTest {

    private static final Instant BASE_TIME = Instant.parse("2027-01-02T22:00:00Z");
    private static final String VALID_TRACEPARENT = "00-7cf92f3577b34da6a3ce929d0e0e4799-00f067aa0ba902c8-01";
    private static final String VALID_IBAN = "AE070331234567890123456";
    private static final String VALID_GB_IBAN = "GB82WEST12345698765432";

    private InMemoryConsentRepository backingRepo;
    private ConsentManagementService consentService;
    private InMemoryPaymentInitiationBindingAdapter bindingAdapter;
    private InMemoryPaymentConsentBindingAuditAdapter auditAdapter;
    private InMemoryPaymentBindingObservabilityAdapter observabilityAdapter;
    private AtomicInteger repoReads;
    private PaymentInitiationConsentBindingService service;
    private Consent activeConsent;

    @BeforeEach
    void setUp() {
        Clock fixedClock = Clock.fixed(BASE_TIME, ZoneOffset.UTC);
        backingRepo = new InMemoryConsentRepository();
        consentService = new ConsentManagementService(backingRepo, fixedClock, Duration.ofMinutes(30));
        bindingAdapter = new InMemoryPaymentInitiationBindingAdapter();
        auditAdapter = new InMemoryPaymentConsentBindingAuditAdapter();
        observabilityAdapter = new InMemoryPaymentBindingObservabilityAdapter();
        repoReads = new AtomicInteger();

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

        activeConsent = consentService.authorizeConsent(
                consentService.createConsent("payments", Duration.ofHours(1)).consentId());
        repoReads.set(0);

        service = new PaymentInitiationConsentBindingService(
                countingRepo,
                bindingAdapter,
                auditAdapter,
                observabilityAdapter,
                fixedClock,
                true,
                50,
                0.80d,
                4,
                PaymentInputValidationPolicy.defaults()
        );
    }

    @Test
    void validatesPolicyBoundsIbanChecksumViolationsReportInvariantsAndFailureTaxonomy() {
        PaymentInputValidationPolicy defaults = PaymentInputValidationPolicy.defaults();
        assertTrue(defaults.enabled());
        assertEquals(128, defaults.maxConsentIdLength());
        assertEquals(128, defaults.maxIdempotencyKeyLength());
        assertEquals(128, defaults.maxInteractionIdLength());
        assertEquals(0, new BigDecimal("1000000.00").compareTo(defaults.maxPaymentAmount()));
        assertEquals(2, defaults.maxAmountScale());
        assertTrue(defaults.requireIbanChecksum());
        assertTrue(defaults.allowedCurrencies().contains("AED"));
        assertFalse(defaults.strictTraceparent());

        // Policy invariant guards fail fast
        assertThrows(IllegalArgumentException.class, () ->
                new PaymentInputValidationPolicy(true, 10, 128, 128, new BigDecimal("100.00"), 2, true, Set.of("AED"), false));
        assertThrows(IllegalArgumentException.class, () ->
                new PaymentInputValidationPolicy(true, 128, 300, 128, new BigDecimal("100.00"), 2, true, Set.of("AED"), false));
        assertThrows(IllegalArgumentException.class, () ->
                new PaymentInputValidationPolicy(true, 128, 128, 8, new BigDecimal("100.00"), 2, true, Set.of("AED"), false));
        assertThrows(IllegalArgumentException.class, () ->
                new PaymentInputValidationPolicy(true, 128, 128, 128, BigDecimal.ZERO, 2, true, Set.of("AED"), false));
        assertThrows(IllegalArgumentException.class, () ->
                new PaymentInputValidationPolicy(true, 128, 128, 128, new BigDecimal("100000001.00"), 2, true, Set.of("AED"), false));
        assertThrows(IllegalArgumentException.class, () ->
                new PaymentInputValidationPolicy(true, 128, 128, 128, new BigDecimal("100.00"), -1, true, Set.of("AED"), false));
        assertThrows(IllegalArgumentException.class, () ->
                new PaymentInputValidationPolicy(true, 128, 128, 128, new BigDecimal("100.00"), 5, true, Set.of("AED"), false));
        assertThrows(IllegalArgumentException.class, () ->
                new PaymentInputValidationPolicy(true, 128, 128, 128, new BigDecimal("100.00"), 2, true, Set.of(), false));
        assertThrows(IllegalArgumentException.class, () ->
                new PaymentInputValidationPolicy(true, 128, 128, 128, new BigDecimal("100.00"), 2, true, Set.of("A1D"), false));

        // Violation and Report invariants
        PaymentInputViolation v = new PaymentInputViolation("creditorAccount", "INVALID_CREDITOR_ACCOUNT", "Bad IBAN");
        assertEquals("creditorAccount", v.field());
        assertThrows(IllegalArgumentException.class, () -> new PaymentInputViolation(" ", "C", "m"));
        assertThrows(IllegalArgumentException.class, () -> new PaymentInputViolation("f", " ", "m"));
        assertThrows(IllegalArgumentException.class, () -> new PaymentInputViolation("f", "C", " "));

        PaymentInputValidationReport invalidRep = PaymentInputValidationReport.invalid(
                "Bearer leaked-cid", List.of(v), "aud-1", "hash-1", VALID_TRACEPARENT, BASE_TIME);
        assertFalse(invalidRep.valid());
        assertEquals("[REDACTED]", invalidRep.consentId());
        assertEquals(1, invalidRep.violationCount());
        assertEquals("INVALID_CREDITOR_ACCOUNT", invalidRep.primaryReasonCode());
        assertThrows(IllegalArgumentException.class, () ->
                PaymentInputValidationReport.invalid("c-1", List.of(), "aud-1", "hash-1", VALID_TRACEPARENT, BASE_TIME));

        // Taxonomy classification for OPF-155 codes
        assertEquals(PaymentBindingFailureCategory.NONE,
                PaymentBindingFailureCategory.classify("PAYMENT_INPUT_VALID"));
        for (String code : List.of(
                "INVALID_CONSENT_ID",
                "INVALID_IDEMPOTENCY_KEY",
                "INVALID_CREDITOR_ACCOUNT",
                "INVALID_PAYMENT_AMOUNT",
                "INVALID_CURRENCY",
                "INVALID_INTERACTION_ID",
                "INVALID_TRACEPARENT",
                "MALFORMED_REQUEST_PAYLOAD",
                "INVALID_QUERY_PARAMETER"
        )) {
            assertEquals(PaymentBindingFailureCategory.VALIDATION_FAILURE,
                    PaymentBindingFailureCategory.classify(code), "Mismatch for " + code);
        }
        assertEquals(PaymentBindingFailureCategory.SYSTEM_FAILURE,
                PaymentBindingFailureCategory.classify("PAYMENT_INPUT_VALIDATION_DISABLED"));

        PaymentInputValidationDisabledException disEx =
                new PaymentInputValidationDisabledException("disabled");
        assertEquals("PAYMENT_INPUT_VALIDATION_DISABLED", disEx.reasonCode());

        // Direct validator & IBAN Mod-97 & masking checks
        assertTrue(PaymentInputValidator.isValidIbanMod97(VALID_IBAN));
        assertTrue(PaymentInputValidator.isValidIbanMod97(VALID_GB_IBAN));
        assertFalse(PaymentInputValidator.isValidIbanMod97("AE980331234567890123456"));
        assertEquals("AE07****3456", PaymentInputValidator.maskIban(VALID_IBAN));
        assertEquals("", PaymentInputValidator.maskIban(null));
        assertEquals("****", PaymentInputValidator.maskIban("short"));

        PaymentInputValidationPolicy relaxedChecksum = new PaymentInputValidationPolicy(
                true, 32, 32, 32, new BigDecimal("5000.00"), 2, false, Set.of("AED", "GBP"), true);
        PaymentInputValidator validator = new PaymentInputValidator(relaxedChecksum);
        assertTrue(validator.validateCreditorAccount("AE980331234567890123456", false).isEmpty());
        assertTrue(validator.validateCreditorAccount("SHORT123", false).isPresent());
        assertTrue(validator.validateCreditorAccount("1234567890123456", false).isPresent());
        assertTrue(validator.validateCreditorAccount("AE07033123456789$123456", false).isPresent());
        assertTrue(validator.validateCreditorAccount("AE07\r\n0331234567890123456", false).isPresent());
        assertTrue(validator.validateConsentId("c".repeat(33), false).isPresent());
        assertTrue(validator.validateIdempotencyKey("k".repeat(33), false).isPresent());
        assertTrue(validator.validateInteractionId("x".repeat(33)).isPresent());
        assertTrue(validator.validateInteractionId("DPoP proof-1").isPresent());
        assertTrue(validator.validateInteractionId("ix-password=abc").isPresent());
        assertTrue(validator.validateCurrency("123", false).isPresent());
        assertTrue(validator.validateCurrency("A\r\n", false).isPresent());
        assertTrue(validator.validateCurrency("USD", false).isPresent());
        assertTrue(validator.validateCurrency("gbp", false).isEmpty());
        assertTrue(validator.validateTraceparent("00-bad").isPresent());
        assertTrue(validator.validateTraceparent(VALID_TRACEPARENT).isEmpty());
        assertTrue(validator.validateTraceparent("x".repeat(129)).isPresent());

        // Extreme scientific notation in payloadFingerprint must NOT OOM
        PaymentInitiationBindingRequest sciReq = new PaymentInitiationBindingRequest(
                "c-1", "idem-sci", VALID_IBAN, new BigDecimal("1E500000"), "AED", "tpp-1", "c-1", "ix-1", VALID_TRACEPARENT);
        assertEquals(64, sciReq.payloadFingerprint().length());
    }

    @Test
    void rejectsMalformedPaymentRequestsBeforeAnyRepositoryReadAndBindsValidNormalizedRequest() {
        // 1. Bad IBAN structure / Mod-97 checksum
        assertEquals("INVALID_CREDITOR_ACCOUNT", assertThrows(PaymentConsentBindingException.class, () ->
                service.initiatePayment(new PaymentInitiationBindingRequest(
                        activeConsent.consentId(), "idem-1", "AE980331234567890123456",
                        new BigDecimal("100.00"), "AED", "tpp-1", activeConsent.consentId(), "ix-1", VALID_TRACEPARENT)))
                .reasonCode());
        assertEquals("INVALID_CREDITOR_ACCOUNT", assertThrows(PaymentConsentBindingException.class, () ->
                service.initiatePayment(new PaymentInitiationBindingRequest(
                        activeConsent.consentId(), "idem-2", "../etc/passwd",
                        new BigDecimal("100.00"), "AED", "tpp-1", activeConsent.consentId(), "ix-2", VALID_TRACEPARENT)))
                .reasonCode());

        // 2. Unsupported or non-alphabetic 3-char currency
        assertEquals("INVALID_CURRENCY", assertThrows(PaymentConsentBindingException.class, () ->
                service.initiatePayment(new PaymentInitiationBindingRequest(
                        activeConsent.consentId(), "idem-3", VALID_IBAN,
                        new BigDecimal("100.00"), "123", "tpp-1", activeConsent.consentId(), "ix-3", VALID_TRACEPARENT)))
                .reasonCode());
        assertEquals("INVALID_CURRENCY", assertThrows(PaymentConsentBindingException.class, () ->
                service.initiatePayment(new PaymentInitiationBindingRequest(
                        activeConsent.consentId(), "idem-4", VALID_IBAN,
                        new BigDecimal("100.00"), "XXX", "tpp-1", activeConsent.consentId(), "ix-4", VALID_TRACEPARENT)))
                .reasonCode());

        // 3. Over-limit, excessive decimal scale, or huge-exponent amount
        assertEquals("INVALID_PAYMENT_AMOUNT", assertThrows(PaymentConsentBindingException.class, () ->
                service.initiatePayment(new PaymentInitiationBindingRequest(
                        activeConsent.consentId(), "idem-5", VALID_IBAN,
                        new BigDecimal("1000000.01"), "AED", "tpp-1", activeConsent.consentId(), "ix-5", VALID_TRACEPARENT)))
                .reasonCode());
        assertEquals("INVALID_PAYMENT_AMOUNT", assertThrows(PaymentConsentBindingException.class, () ->
                service.initiatePayment(new PaymentInitiationBindingRequest(
                        activeConsent.consentId(), "idem-6", VALID_IBAN,
                        new BigDecimal("10.123"), "AED", "tpp-1", activeConsent.consentId(), "ix-6", VALID_TRACEPARENT)))
                .reasonCode());
        assertEquals("INVALID_PAYMENT_AMOUNT", assertThrows(PaymentConsentBindingException.class, () ->
                service.initiatePayment(new PaymentInitiationBindingRequest(
                        activeConsent.consentId(), "idem-7", VALID_IBAN,
                        new BigDecimal("1E500000"), "AED", "tpp-1", activeConsent.consentId(), "ix-7", VALID_TRACEPARENT)))
                .reasonCode());

        // 4. Malformed consentId, idempotencyKey, interactionId, traceparent
        assertEquals("INVALID_CONSENT_ID", assertThrows(PaymentConsentBindingException.class, () ->
                service.initiatePayment(new PaymentInitiationBindingRequest(
                        "../bad-cid", "idem-8", VALID_IBAN,
                        new BigDecimal("100.00"), "AED", "tpp-1", "../bad-cid", "ix-8", VALID_TRACEPARENT)))
                .reasonCode());
        assertEquals("INVALID_IDEMPOTENCY_KEY", assertThrows(PaymentConsentBindingException.class, () ->
                service.initiatePayment(new PaymentInitiationBindingRequest(
                        activeConsent.consentId(), "bad key!", VALID_IBAN,
                        new BigDecimal("100.00"), "AED", "tpp-1", activeConsent.consentId(), "ix-9", VALID_TRACEPARENT)))
                .reasonCode());
        assertEquals("INVALID_INTERACTION_ID", assertThrows(PaymentConsentBindingException.class, () ->
                service.initiatePayment(new PaymentInitiationBindingRequest(
                        activeConsent.consentId(), "idem-10", VALID_IBAN,
                        new BigDecimal("100.00"), "AED", "tpp-1", activeConsent.consentId(), "ix\r\nBad: 1", VALID_TRACEPARENT)))
                .reasonCode());
        assertEquals("INVALID_TRACEPARENT", assertThrows(PaymentConsentBindingException.class, () ->
                service.initiatePayment(new PaymentInitiationBindingRequest(
                        activeConsent.consentId(), "idem-11", VALID_IBAN,
                        new BigDecimal("100.00"), "AED", "tpp-1", activeConsent.consentId(), "ix-11", "00-abc\r\nX: 1")))
                .reasonCode());

        // 5. Read-endpoint validation on malformed consentId / idempotencyKey
        assertThrows(IllegalArgumentException.class, () -> service.getAuditTrail("../bad"));
        assertThrows(IllegalArgumentException.class, () -> service.getAuditTrailByIdempotencyKey("bad key!"));
        assertThrows(IllegalArgumentException.class, () -> service.getRecentFailures("../bad", 5));

        // ZERO repository reads for all rejected malformed inputs
        assertEquals(0, repoReads.get());

        // 6. Valid lowercase IBAN & currency bind cleanly (exactly 1 repo read)
        PaymentInitiationReceipt receipt = service.initiatePayment(new PaymentInitiationBindingRequest(
                activeConsent.consentId(), "idem-valid-155", VALID_IBAN.toLowerCase(),
                new BigDecimal("250.50"), "aed", "tpp-1", activeConsent.consentId(), "ix-valid-1", VALID_TRACEPARENT));
        assertEquals("INITIATED", receipt.status());
        assertEquals("AED", receipt.currency());
        assertEquals(VALID_IBAN, receipt.creditorAccount());
        assertEquals(1, repoReads.get());
        assertTrue(service.verifyAuditIntegrity());
    }

    @Test
    void supportsPreflightValidationKillSwitchIoBudgetAndTwelveFactorConfig() throws IOException {
        // 1. Valid preflight returns masked IBAN, normalized currency, fingerprint, audit evidence, and 0 repo reads
        PaymentInputValidationReport ok = service.validatePaymentInput(new PaymentInitiationBindingRequest(
                activeConsent.consentId(), "idem-pre-1", VALID_IBAN,
                new BigDecimal("350.00"), "aed", "tpp-155", activeConsent.consentId(), "ix-pre-1", VALID_TRACEPARENT));
        assertTrue(ok.valid());
        assertEquals("PAYMENT_INPUT_VALID", ok.primaryReasonCode());
        assertEquals("AE07****3456", ok.maskedCreditorAccount());
        assertEquals("AED", ok.normalizedCurrency());
        assertEquals(64, ok.payloadFingerprint().length());
        assertEquals(0, ok.violationCount());
        assertEquals(0, repoReads.get());

        // 2. Null or mismatched-consent preflight fails closed
        assertEquals("INVALID_PAYMENT_REQUEST", assertThrows(PaymentConsentBindingException.class, () ->
                service.validatePaymentInput(null)).reasonCode());
        assertEquals("CONSENT_TOKEN_MISMATCH", assertThrows(PaymentConsentBindingException.class, () ->
                service.validatePaymentInput(new PaymentInitiationBindingRequest(
                        activeConsent.consentId(), "idem-pre-mis", VALID_IBAN,
                        new BigDecimal("100.00"), "AED", "tpp-155", "c-other", "ix-pre-2", VALID_TRACEPARENT)))
                .reasonCode());

        // 3. Invalid preflight aggregates all violations with 0 repo reads
        PaymentInputValidationReport bad = service.validatePaymentInput(new PaymentInitiationBindingRequest(
                activeConsent.consentId(), "bad key!", "INVALID",
                new BigDecimal("-5.00"), "ZZZ", "tpp-155", activeConsent.consentId(), "Bearer secret", VALID_TRACEPARENT));
        assertFalse(bad.valid());
        assertEquals(5, bad.violationCount());
        assertEquals(0, repoReads.get());

        // 4. Kill switch disabled -> 503 on preflight, core binding still works
        PaymentInputValidationPolicy disabledPolicy = new PaymentInputValidationPolicy(
                false, 128, 128, 128, new BigDecimal("1000000.00"), 2, true,
                PaymentInputValidationPolicy.DEFAULT_ALLOWED_CURRENCIES, false);
        PaymentInitiationConsentBindingService disabledService = new PaymentInitiationConsentBindingService(
                backingRepo, bindingAdapter, auditAdapter, observabilityAdapter,
                Clock.fixed(BASE_TIME, ZoneOffset.UTC), true, 50, 0.80d, 4, disabledPolicy);
        assertThrows(PaymentInputValidationDisabledException.class, () ->
                disabledService.validatePaymentInput(new PaymentInitiationBindingRequest(
                        activeConsent.consentId(), "idem-ks-1", VALID_IBAN,
                        new BigDecimal("50.00"), "AED", "tpp-155", activeConsent.consentId(), "ix-ks-1", VALID_TRACEPARENT)));
        PaymentInitiationReceipt ksReceipt = disabledService.initiatePayment(new PaymentInitiationBindingRequest(
                activeConsent.consentId(), "idem-ks-ok", VALID_IBAN,
                new BigDecimal("50.00"), "AED", "tpp-155", activeConsent.consentId(), "ix-ks-2", VALID_TRACEPARENT));
        assertEquals("INITIATED", ksReceipt.status());

        // 5. Layer 1 I/O budget: 100 malformed rejections = 0 repo reads, < 500 ms, 0 filesystem scans
        long startNanos = System.nanoTime();
        for (int i = 0; i < 100; i++) {
            assertThrows(PaymentConsentBindingException.class, () ->
                    service.initiatePayment(new PaymentInitiationBindingRequest(
                            activeConsent.consentId(), "idem-io", "AE980331234567890123456",
                            new BigDecimal("10.00"), "AED", "tpp-155", activeConsent.consentId(), "ix-io", VALID_TRACEPARENT)));
        }
        long elapsedMs = (System.nanoTime() - startNanos) / 1_000_000L;
        assertEquals(0, repoReads.get());
        assertTrue(elapsedMs <= 500L, "Validation burst exceeded 500 ms budget: " + elapsedMs + " ms");

        for (String rel : List.of(
                "src/main/java/com/xbank/opf/party/domain/model/PaymentInputValidator.java",
                "src/main/java/com/xbank/opf/party/domain/model/PaymentInputValidationPolicy.java",
                "src/main/java/com/xbank/opf/party/application/service/PaymentInitiationConsentBindingService.java",
                "src/main/java/com/xbank/opf/party/infrastructure/adapter/in/web/PaymentInitiationBindingController.java"
        )) {
            String src = Files.readString(Path.of(rel), StandardCharsets.UTF_8);
            assertFalse(src.contains("Files.walk"));
            assertFalse(src.contains("Files.list"));
            assertFalse(src.contains("java.io.File"));
        }

        // 6. Twelve-Factor config validation for opf.payment-input-validation.*
        new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(ValidationAutoConfiguration.class))
                .withUserConfiguration(PropsConfig.class)
                .withPropertyValues(
                        "opf.payment-input-validation.max-consent-id-length=4",
                        "opf.payment-input-validation.allowed-currencies=123"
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
                        "opf.payment-input-validation.enabled=true",
                        "opf.payment-input-validation.max-consent-id-length=96",
                        "opf.payment-input-validation.max-idempotency-key-length=96",
                        "opf.payment-input-validation.max-interaction-id-length=96",
                        "opf.payment-input-validation.max-payment-amount=250000.00",
                        "opf.payment-input-validation.max-amount-scale=2",
                        "opf.payment-input-validation.require-iban-checksum=true",
                        "opf.payment-input-validation.allowed-currencies=AED,USD,GBP",
                        "opf.payment-input-validation.strict-traceparent=true"
                )
                .run(ctx -> {
                    assertNull(ctx.getStartupFailure());
                    PartyModuleProperties props = ctx.getBean(PartyModuleProperties.class);
                    PartyModuleProperties.PaymentInputValidation cfg = props.getPaymentInputValidation();
                    assertTrue(cfg.isEnabled());
                    assertEquals(96, cfg.getMaxConsentIdLength());
                    assertEquals(96, cfg.getMaxIdempotencyKeyLength());
                    assertEquals(96, cfg.getMaxInteractionIdLength());
                    assertEquals(0, new BigDecimal("250000.00").compareTo(cfg.getMaxPaymentAmount()));
                    assertEquals(2, cfg.getMaxAmountScale());
                    assertTrue(cfg.isRequireIbanChecksum());
                    assertTrue(cfg.getAllowedCurrencies().contains("GBP"));
                    assertTrue(cfg.isStrictTraceparent());

                    PartyCapacityConfig capacityConfig = new PartyCapacityConfig();
                    BindPaymentInitiationConsentUseCase wired = capacityConfig.bindPaymentInitiationConsentUseCase(
                            backingRepo,
                            new InMemoryPaymentInitiationBindingAdapter(),
                            auditAdapter,
                            new InMemoryPaymentBindingObservabilityAdapter(),
                            props
                    );
                    assertEquals(PaymentBindingObservabilitySnapshot.HEALTH_HEALTHY,
                            wired.getObservabilityDiagnostics().healthStatus());
                    PaymentInputValidationReport wiredReport = wired.validatePaymentInput(new PaymentInitiationBindingRequest(
                            activeConsent.consentId(), "idem-w-1", VALID_GB_IBAN,
                            new BigDecimal("100.00"), "GBP", "tpp-155", activeConsent.consentId(), "ix-w-1", "bad-tp"));
                    assertFalse(wiredReport.valid());
                    assertEquals("INVALID_TRACEPARENT", wiredReport.primaryReasonCode());
                });
    }

    @Configuration
    @EnableConfigurationProperties(PartyModuleProperties.class)
    static class PropsConfig {
    }
}
