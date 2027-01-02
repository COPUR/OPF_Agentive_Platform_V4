package com.xbank.opf.party.application.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.xbank.opf.party.application.port.in.BindPaymentInitiationConsentUseCase;
import com.xbank.opf.party.domain.model.Consent;
import com.xbank.opf.party.domain.model.PaymentAuditQueryDisabledException;
import com.xbank.opf.party.domain.model.PaymentBindingAuditPage;
import com.xbank.opf.party.domain.model.PaymentBindingAuditQuery;
import com.xbank.opf.party.domain.model.PaymentBindingAuditVerificationReport;
import com.xbank.opf.party.domain.model.PaymentBindingFailureCategory;
import com.xbank.opf.party.domain.model.PaymentBindingObservabilitySnapshot;
import com.xbank.opf.party.domain.model.PaymentConsentBindingAuditRecord;
import com.xbank.opf.party.domain.model.PaymentConsentBindingException;
import com.xbank.opf.party.domain.model.PaymentInitiationBindingRequest;
import com.xbank.opf.party.domain.model.PaymentInitiationReceipt;
import com.xbank.opf.party.domain.port.out.PaymentConsentBindingAuditPort;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryConsentRepository;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryPaymentConsentBindingAuditAdapter;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryPaymentInitiationBindingAdapter;
import com.xbank.opf.party.infrastructure.adapter.out.telemetry.InMemoryPaymentBindingObservabilityAdapter;
import com.xbank.opf.party.infrastructure.config.PartyCapacityConfig;
import com.xbank.opf.party.infrastructure.config.PartyModuleProperties;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.context.properties.bind.validation.BindValidationException;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.validation.autoconfigure.ValidationAutoConfiguration;
import org.springframework.context.annotation.Configuration;

/**
 * Unit, domain, anchored retention, tamper pinpointing, filtered cursor pagination, kill switch,
 * Twelve-Factor config, and Layer 1 I/O budget tests for OPF-153 payment binding audit trail.
 */
class PaymentConsentBindingAuditTrailFollowupTest {

    private static final Instant BASE_TIME = Instant.parse("2027-01-02T19:00:00Z");
    private static final String VALID_TRACEPARENT = "00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01";

    private InMemoryConsentRepository consentRepository;
    private ConsentManagementService consentService;
    private InMemoryPaymentInitiationBindingAdapter bindingAdapter;
    private InMemoryPaymentConsentBindingAuditAdapter auditAdapter;
    private PaymentInitiationConsentBindingService service;

    @BeforeEach
    void setUp() {
        Clock fixedClock = Clock.fixed(BASE_TIME, ZoneOffset.UTC);
        consentRepository = new InMemoryConsentRepository();
        consentService = new ConsentManagementService(consentRepository, fixedClock, Duration.ofMinutes(30));
        bindingAdapter = new InMemoryPaymentInitiationBindingAdapter();
        auditAdapter = new InMemoryPaymentConsentBindingAuditAdapter(32);
        service = new PaymentInitiationConsentBindingService(
                consentRepository,
                bindingAdapter,
                auditAdapter,
                new InMemoryPaymentBindingObservabilityAdapter(),
                fixedClock,
                true,
                50,
                0.50d,
                4,
                true,
                10
        );
    }

    @Test
    void validatesDomainModelsFailureTaxonomyExceptionsAndDefaultPortMethods() {
        assertEquals(PaymentBindingFailureCategory.VALIDATION_FAILURE,
                PaymentBindingFailureCategory.classify("INVALID_AUDIT_QUERY"));
        assertEquals(PaymentBindingFailureCategory.SYSTEM_FAILURE,
                PaymentBindingFailureCategory.classify("PAYMENT_AUDIT_QUERY_DISABLED"));

        PaymentAuditQueryDisabledException dis1 = new PaymentAuditQueryDisabledException("disabled");
        assertEquals("PAYMENT_AUDIT_QUERY_DISABLED", dis1.reasonCode());
        assertNull(dis1.traceparent());
        PaymentAuditQueryDisabledException dis2 =
                new PaymentAuditQueryDisabledException("disabled", VALID_TRACEPARENT);
        assertEquals(VALID_TRACEPARENT, dis2.traceparent());

        PaymentBindingAuditQuery validQuery = new PaymentBindingAuditQuery(
                " c-1 ", PaymentConsentBindingAuditRecord.Outcome.GRANTED, " idem-1 ", " ix-1 ", 0L, 10);
        assertEquals("c-1", validQuery.consentId());
        assertEquals("idem-1", validQuery.idempotencyKey());
        assertEquals("ix-1", validQuery.interactionId());
        assertThrows(IllegalArgumentException.class, () ->
                new PaymentBindingAuditQuery(" ", null, null, null, null, 10));
        assertThrows(IllegalArgumentException.class, () ->
                new PaymentBindingAuditQuery("c-1", null, null, null, -1L, 10));
        assertThrows(IllegalArgumentException.class, () ->
                new PaymentBindingAuditQuery("c-1", null, null, null, null, 0));
        assertThrows(IllegalArgumentException.class, () ->
                new PaymentBindingAuditQuery("c-1", null, null, null, null, 501));

        PaymentBindingAuditPage emptyPage = new PaymentBindingAuditPage(
                "c-1", true, 0L, PaymentConsentBindingAuditRecord.GENESIS_HASH, 0L,
                PaymentConsentBindingAuditRecord.GENESIS_HASH, 0, false, null);
        assertTrue(emptyPage.entries().isEmpty());
        PaymentBindingAuditVerificationReport emptyReport = new PaymentBindingAuditVerificationReport(
                "c-1", true, 0L, 0L, 0L, 0L, 0L, 0L, PaymentConsentBindingAuditRecord.GENESIS_HASH, 0L,
                PaymentConsentBindingAuditRecord.GENESIS_HASH, null, null, BASE_TIME);
        assertEquals("", emptyReport.failureDetail());

        assertThrows(IllegalArgumentException.class, () -> new InMemoryPaymentConsentBindingAuditAdapter(0));
        assertThrows(IllegalArgumentException.class, () -> new InMemoryPaymentConsentBindingAuditAdapter(100_001));

        // Default PaymentConsentBindingAuditPort methods including sequence-gap detection
        PaymentConsentBindingAuditRecord e1 = PaymentConsentBindingAuditRecord.create(
                1L, "aud-1", "c-1", "pay-1", "idem-1", "tpp-1", "ix-1",
                PaymentConsentBindingAuditRecord.Outcome.GRANTED, "AUTHORISED", "CONSUMED",
                "PAYMENT_CONSENT_BOUND", "fp-1", PaymentConsentBindingAuditRecord.GENESIS_HASH, BASE_TIME);
        PaymentConsentBindingAuditRecord eGap = PaymentConsentBindingAuditRecord.create(
                3L, "aud-3", "c-1", "pay-1", "idem-1", "tpp-1", "ix-3",
                PaymentConsentBindingAuditRecord.Outcome.IDEMPOTENT_REPLAY, "CONSUMED", "CONSUMED",
                "IDEMPOTENT_REPLAY_RETURNED", "fp-1", e1.entryHash(), BASE_TIME.plusSeconds(1));
        PaymentConsentBindingAuditRecord eDeny = PaymentConsentBindingAuditRecord.create(
                4L, "aud-4", "c-1", null, "idem-2", "tpp-1", "ix-4",
                PaymentConsentBindingAuditRecord.Outcome.DENIED, "CONSUMED", "CONSUMED",
                "CONSENT_ALREADY_CONSUMED", "fp-1", eGap.entryHash(), BASE_TIME.plusSeconds(2));
        List<PaymentConsentBindingAuditRecord> gapped = List.of(e1, eGap, eDeny);

        PaymentConsentBindingAuditPort customPort = new PaymentConsentBindingAuditPort() {
            @Override
            public PaymentConsentBindingAuditRecord append(
                    String a, String c, String p, String ik, String cl, String ix,
                    PaymentConsentBindingAuditRecord.Outcome o, String fs, String ts, String r, String fp, Instant t
            ) {
                return e1;
            }

            @Override
            public PaymentConsentBindingAuditRecord record(PaymentConsentBindingAuditRecord entry) {
                return entry;
            }

            @Override
            public List<PaymentConsentBindingAuditRecord> findByConsentId(String consentId) {
                return gapped;
            }

            @Override
            public List<PaymentConsentBindingAuditRecord> findByIdempotencyKey(String idempotencyKey) {
                return gapped;
            }

            @Override
            public List<PaymentConsentBindingAuditRecord> findAll() {
                return gapped;
            }

            @Override
            public boolean verifyChainIntegrity() {
                return false;
            }
        };
        assertEquals(3, customPort.retainedSize());
        PaymentBindingAuditPage customPage = customPort.query(
                new PaymentBindingAuditQuery(
                        "c-1", PaymentConsentBindingAuditRecord.Outcome.GRANTED, "idem-1", "ix-1", 0L, 5),
                BASE_TIME);
        assertEquals(1, customPage.entries().size());
        PaymentBindingAuditVerificationReport gapReport = customPort.verifyIntegrityReport("c-1", BASE_TIME);
        assertFalse(gapReport.chainVerified());
        assertEquals(3L, gapReport.firstBrokenSequence());
        assertTrue(gapReport.failureDetail().contains("sequence"));

        PaymentConsentBindingAuditPort emptyCustom = new PaymentConsentBindingAuditPort() {
            @Override
            public PaymentConsentBindingAuditRecord append(
                    String a, String c, String p, String ik, String cl, String ix,
                    PaymentConsentBindingAuditRecord.Outcome o, String fs, String ts, String r, String fp, Instant t
            ) {
                return e1;
            }

            @Override
            public PaymentConsentBindingAuditRecord record(PaymentConsentBindingAuditRecord entry) {
                return entry;
            }

            @Override
            public List<PaymentConsentBindingAuditRecord> findByConsentId(String consentId) {
                return List.of();
            }

            @Override
            public List<PaymentConsentBindingAuditRecord> findByIdempotencyKey(String idempotencyKey) {
                return List.of();
            }

            @Override
            public List<PaymentConsentBindingAuditRecord> findAll() {
                return List.of();
            }

            @Override
            public boolean verifyChainIntegrity() {
                return true;
            }
        };
        assertTrue(emptyCustom.verifyIntegrityReport(null, BASE_TIME).chainVerified());
        assertTrue(emptyCustom.query(new PaymentBindingAuditQuery("c-1", null, null, null, null, 5), BASE_TIME)
                .entries().isEmpty());
    }

    @Test
    void enforcesAnchoredBoundedRetentionFilteredPaginationKillSwitchAndConstructorValidation() {
        Consent c1 = consentService.authorizeConsent(
                consentService.createConsent("payments", Duration.ofHours(2)).consentId());
        Consent c2 = consentService.authorizeConsent(
                consentService.createConsent("payments", Duration.ofHours(2)).consentId());

        // 1. Empty verification report returns genesis hash
        PaymentBindingAuditVerificationReport initial = service.verifyAuditTrail(c1.consentId());
        assertTrue(initial.chainVerified());
        assertEquals(0L, initial.totalEntriesVerified());
        assertEquals(PaymentConsentBindingAuditRecord.GENESIS_HASH, initial.headHash());

        // 2. Write 40 entries (> maxEntries=32) across c1 (1 GRANTED + replays) and c2 (1 GRANTED + denials)
        service.initiatePayment(new PaymentInitiationBindingRequest(
                c1.consentId(), "idem-153-c1", "AE070331234567890123456",
                new BigDecimal("100.00"), "AED", "tpp-153", c1.consentId(), "ix-c1-1", VALID_TRACEPARENT));
        service.initiatePayment(new PaymentInitiationBindingRequest(
                c2.consentId(), "idem-153-c2", "AE070331234567890123456",
                new BigDecimal("50.00"), "AED", "tpp-153", c2.consentId(), "ix-c2-1", VALID_TRACEPARENT));
        for (int i = 3; i <= 40; i++) {
            if (i % 4 == 0) {
                int idx = i;
                assertThrows(PaymentConsentBindingException.class, () -> service.initiatePayment(
                        new PaymentInitiationBindingRequest(
                                c2.consentId(), "idem-153-deny-" + idx, "AE070331234567890123456",
                                new BigDecimal("50.00"), "AED", "tpp-153", c2.consentId(), "ix-deny-" + idx, VALID_TRACEPARENT)));
            } else {
                service.initiatePayment(new PaymentInitiationBindingRequest(
                        c1.consentId(), "idem-153-c1", "AE070331234567890123456",
                        new BigDecimal("100.00"), "AED", "tpp-153", c1.consentId(), "ix-c1-" + i, VALID_TRACEPARENT));
            }
        }
        assertEquals(32, auditAdapter.retainedSize());
        assertTrue(service.verifyAuditIntegrity());

        PaymentBindingAuditVerificationReport anchored = service.verifyAuditTrail(c1.consentId(), VALID_TRACEPARENT);
        assertTrue(anchored.chainVerified());
        assertEquals(8L, anchored.anchorSequence());
        assertNotEquals(PaymentConsentBindingAuditRecord.GENESIS_HASH, anchored.anchorPreviousHash());
        assertEquals(40L, anchored.headSequence());
        assertEquals(32L, anchored.totalEntriesVerified());
        assertEquals(24L, anchored.consentEntryCount());
        assertEquals(24L, anchored.idempotentReplayCount());

        // 3. Cursor pagination & filtering by outcome/idempotencyKey/interactionId
        PaymentBindingAuditPage page1 = service.queryAuditTrail(
                new PaymentBindingAuditQuery(
                        c1.consentId(), PaymentConsentBindingAuditRecord.Outcome.IDEMPOTENT_REPLAY,
                        "idem-153-c1", null, null, 5));
        assertEquals(5, page1.entries().size());
        assertEquals(24, page1.totalMatching());
        assertTrue(page1.truncated());
        long lastSeq = page1.entries().get(4).sequence();
        PaymentBindingAuditPage page2 = service.queryAuditTrail(
                new PaymentBindingAuditQuery(
                        c1.consentId(), PaymentConsentBindingAuditRecord.Outcome.IDEMPOTENT_REPLAY,
                        "idem-153-c1", null, lastSeq, 5),
                VALID_TRACEPARENT);
        assertEquals(5, page2.entries().size());
        assertTrue(page2.entries().get(0).sequence() > lastSeq);

        PaymentBindingAuditPage byIx = service.queryAuditTrail(
                new PaymentBindingAuditQuery(c1.consentId(), null, null, "ix-c1-39", null, 5),
                VALID_TRACEPARENT);
        assertEquals(1, byIx.entries().size());
        assertEquals("ix-c1-39", byIx.entries().get(0).interactionId());

        assertThrows(IllegalArgumentException.class, () -> service.queryAuditTrail(
                new PaymentBindingAuditQuery(c1.consentId(), null, null, null, null, 11), VALID_TRACEPARENT));
        assertThrows(IllegalArgumentException.class, () -> service.queryAuditTrail(null, VALID_TRACEPARENT));

        // 4. Kill switch disabled -> query/verify throw 503 with traceparent, while binding writes continue
        PaymentInitiationConsentBindingService disabledQueryService = new PaymentInitiationConsentBindingService(
                consentRepository, bindingAdapter, auditAdapter, new InMemoryPaymentBindingObservabilityAdapter(),
                Clock.fixed(BASE_TIME, ZoneOffset.UTC), true, 50, 0.50d, 4, false, 10);
        PaymentInitiationReceipt written = disabledQueryService.initiatePayment(new PaymentInitiationBindingRequest(
                c1.consentId(), "idem-153-c1", "AE070331234567890123456",
                new BigDecimal("100.00"), "AED", "tpp-153", c1.consentId(), "ix-still-writes", VALID_TRACEPARENT));
        assertEquals(41L, written.auditSequence());

        PaymentAuditQueryDisabledException qDis = assertThrows(PaymentAuditQueryDisabledException.class, () ->
                disabledQueryService.queryAuditTrail(
                        new PaymentBindingAuditQuery(c1.consentId(), null, null, null, null, 5), VALID_TRACEPARENT));
        assertEquals(VALID_TRACEPARENT, qDis.traceparent());
        PaymentAuditQueryDisabledException vDis = assertThrows(PaymentAuditQueryDisabledException.class, () ->
                disabledQueryService.verifyAuditTrail(c1.consentId(), VALID_TRACEPARENT));
        assertEquals(VALID_TRACEPARENT, vDis.traceparent());

        // 5. Invalid maxAuditQueryItems constructor bounds fail fast
        assertThrows(IllegalArgumentException.class, () -> new PaymentInitiationConsentBindingService(
                consentRepository, bindingAdapter, auditAdapter, new InMemoryPaymentBindingObservabilityAdapter(),
                Clock.fixed(BASE_TIME, ZoneOffset.UTC), true, 50, 0.50d, 4, true, 0));
        assertThrows(IllegalArgumentException.class, () -> new PaymentInitiationConsentBindingService(
                consentRepository, bindingAdapter, auditAdapter, new InMemoryPaymentBindingObservabilityAdapter(),
                Clock.fixed(BASE_TIME, ZoneOffset.UTC), true, 50, 0.50d, 4, true, 501));
    }

    @Test
    void validatesTwelveFactorPaymentAuditConfigAndZeroFilesystemScans() throws Exception {
        for (String rel : List.of(
                "src/main/java/com/xbank/opf/party/application/service/PaymentInitiationConsentBindingService.java",
                "src/main/java/com/xbank/opf/party/infrastructure/adapter/in/web/PaymentInitiationBindingController.java",
                "src/main/java/com/xbank/opf/party/infrastructure/adapter/out/persistence/InMemoryPaymentConsentBindingAuditAdapter.java"
        )) {
            String src = Files.readString(Path.of(rel), StandardCharsets.UTF_8);
            assertFalse(src.contains("Files.walk"));
            assertFalse(src.contains("Files.list"));
            assertFalse(src.contains("java.io.File"));
        }

        new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(ValidationAutoConfiguration.class))
                .withUserConfiguration(PropsConfig.class)
                .withPropertyValues(
                        "opf.payment-binding-audit.max-entries=0",
                        "opf.payment-binding-audit.max-query-items=0"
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
                        "opf.payment-binding-audit.query-enabled=true",
                        "opf.payment-binding-audit.max-entries=2048",
                        "opf.payment-binding-audit.max-query-items=25"
                )
                .run(ctx -> {
                    assertNull(ctx.getStartupFailure());
                    PartyModuleProperties props = ctx.getBean(PartyModuleProperties.class);
                    assertTrue(props.getPaymentBindingAudit().isQueryEnabled());
                    assertEquals(2048, props.getPaymentBindingAudit().getMaxEntries());
                    assertEquals(25, props.getPaymentBindingAudit().getMaxQueryItems());

                    PartyCapacityConfig capacityConfig = new PartyCapacityConfig();
                    PaymentConsentBindingAuditPort wiredAudit = capacityConfig.paymentConsentBindingAuditPort(props);
                    BindPaymentInitiationConsentUseCase wired = capacityConfig.bindPaymentInitiationConsentUseCase(
                            consentRepository,
                            bindingAdapter,
                            wiredAudit,
                            new InMemoryPaymentBindingObservabilityAdapter(),
                            props
                    );
                    assertEquals(PaymentBindingObservabilitySnapshot.HEALTH_HEALTHY,
                            wired.getObservabilityDiagnostics().healthStatus());
                    assertTrue(wired.verifyAuditTrail(null).chainVerified());
                });
    }

    @Configuration
    @EnableConfigurationProperties(PartyModuleProperties.class)
    static class PropsConfig {
    }
}
