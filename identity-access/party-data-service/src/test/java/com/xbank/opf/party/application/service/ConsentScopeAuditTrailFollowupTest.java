package com.xbank.opf.party.application.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.xbank.opf.party.application.port.in.EnforceConsentScopeUseCase;
import com.xbank.opf.party.domain.model.Consent;
import com.xbank.opf.party.domain.model.ConsentAuditQueryDisabledException;
import com.xbank.opf.party.domain.model.ConsentEnforcementFailureCategory;
import com.xbank.opf.party.domain.model.ConsentObservabilitySnapshot;
import com.xbank.opf.party.domain.model.ConsentScopeAuditEntry;
import com.xbank.opf.party.domain.model.ConsentScopeAuditPage;
import com.xbank.opf.party.domain.model.ConsentScopeAuditQuery;
import com.xbank.opf.party.domain.model.ConsentScopeAuditVerificationReport;
import com.xbank.opf.party.domain.model.ConsentScopeEnforcementDecision;
import com.xbank.opf.party.domain.model.ConsentScopeEnforcementException;
import com.xbank.opf.party.domain.model.ConsentTokenContext;
import com.xbank.opf.party.domain.port.out.ConsentScopeAuditPort;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryAispDataAdapter;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryConsentRepository;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryConsentScopeAuditAdapter;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryConsentScopeIdempotencyAdapter;
import com.xbank.opf.party.infrastructure.adapter.out.telemetry.InMemoryConsentScopeObservabilityAdapter;
import com.xbank.opf.party.infrastructure.config.PartyCapacityConfig;
import com.xbank.opf.party.infrastructure.config.PartyModuleProperties;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.context.properties.bind.validation.BindValidationException;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.validation.autoconfigure.ValidationAutoConfiguration;
import org.springframework.context.annotation.Configuration;

/**
 * Unit, domain, anchored retention, tamper detection, filtered pagination, kill switch,
 * Twelve-Factor config, and Layer 1 I/O budget tests for OPF-152 consent scope audit trail.
 */
class ConsentScopeAuditTrailFollowupTest {

    private static final Instant BASE_TIME = Instant.parse("2027-01-02T17:30:00Z");
    private static final String VALID_TRACEPARENT = "00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01";

    private InMemoryConsentRepository consentRepository;
    private ConsentManagementService consentService;
    private InMemoryConsentScopeAuditAdapter auditAdapter;
    private ConsentScopeEnforcementService service;

    @BeforeEach
    void setUp() {
        Clock fixedClock = Clock.fixed(BASE_TIME, ZoneOffset.UTC);
        consentRepository = new InMemoryConsentRepository();
        consentService = new ConsentManagementService(consentRepository, fixedClock, Duration.ofMinutes(30));
        auditAdapter = new InMemoryConsentScopeAuditAdapter(32);
        service = new ConsentScopeEnforcementService(
                consentRepository,
                new InMemoryAispDataAdapter(),
                auditAdapter,
                new InMemoryConsentScopeObservabilityAdapter(),
                new InMemoryConsentScopeIdempotencyAdapter(64),
                fixedClock,
                true,
                50,
                0.50d,
                4,
                true,
                Duration.ofMinutes(30),
                false,
                true,
                10
        );
    }

    @Test
    void validatesDomainModelsFailureTaxonomyExceptionsAndDefaultPortMethods() {
        assertEquals(ConsentEnforcementFailureCategory.VALIDATION_FAILURE,
                ConsentEnforcementFailureCategory.classify("INVALID_AUDIT_QUERY"));
        assertEquals(ConsentEnforcementFailureCategory.SYSTEM_FAILURE,
                ConsentEnforcementFailureCategory.classify("CONSENT_AUDIT_QUERY_DISABLED"));

        ConsentAuditQueryDisabledException dis1 = new ConsentAuditQueryDisabledException("disabled");
        assertEquals("CONSENT_AUDIT_QUERY_DISABLED", dis1.reasonCode());
        assertNull(dis1.traceparent());
        ConsentAuditQueryDisabledException dis2 =
                new ConsentAuditQueryDisabledException("disabled", VALID_TRACEPARENT);
        assertEquals(VALID_TRACEPARENT, dis2.traceparent());

        // Query invariants
        ConsentScopeAuditQuery validQuery = new ConsentScopeAuditQuery(
                " c-1 ", ConsentScopeEnforcementDecision.Outcome.GRANTED, " ix-1 ", 0L, 10);
        assertEquals("c-1", validQuery.consentId());
        assertEquals("ix-1", validQuery.interactionId());
        assertThrows(IllegalArgumentException.class, () ->
                new ConsentScopeAuditQuery(" ", null, null, null, 10));
        assertThrows(IllegalArgumentException.class, () ->
                new ConsentScopeAuditQuery("c-1", null, null, -1L, 10));
        assertThrows(IllegalArgumentException.class, () ->
                new ConsentScopeAuditQuery("c-1", null, null, null, 0));
        assertThrows(IllegalArgumentException.class, () ->
                new ConsentScopeAuditQuery("c-1", null, null, null, 501));

        // Page and report invariants
        ConsentScopeAuditPage emptyPage = new ConsentScopeAuditPage(
                "c-1", true, 0L, ConsentScopeAuditEntry.GENESIS_HASH, 0L,
                ConsentScopeAuditEntry.GENESIS_HASH, 0, false, null);
        assertTrue(emptyPage.entries().isEmpty());
        ConsentScopeAuditVerificationReport emptyReport = new ConsentScopeAuditVerificationReport(
                "c-1", true, 0L, 0L, 0L, 0L, 0L, ConsentScopeAuditEntry.GENESIS_HASH, 0L,
                ConsentScopeAuditEntry.GENESIS_HASH, null, null, BASE_TIME);
        assertEquals("", emptyReport.failureDetail());

        // Adapter bounds
        assertThrows(IllegalArgumentException.class, () -> new InMemoryConsentScopeAuditAdapter(0));
        assertThrows(IllegalArgumentException.class, () -> new InMemoryConsentScopeAuditAdapter(100_001));

        // Default ConsentScopeAuditPort methods (for custom/mock ports) including sequence-gap detection
        ConsentScopeAuditEntry e1 = ConsentScopeAuditEntry.create(
                1L, "aud-1", "c-1", "tpp-1", "ix-1",
                ConsentScopeEnforcementDecision.Outcome.GRANTED, "CONSENT_SCOPE_GRANTED",
                "balances", "accounts balances", ConsentScopeAuditEntry.GENESIS_HASH, BASE_TIME);
        ConsentScopeAuditEntry eGap = ConsentScopeAuditEntry.create(
                3L, "aud-3", "c-1", "tpp-1", "ix-3",
                ConsentScopeEnforcementDecision.Outcome.DENIED, "CONSENT_REVOKED",
                "balances", "accounts balances", e1.entryHash(), BASE_TIME.plusSeconds(1));
        List<ConsentScopeAuditEntry> gapped = List.of(e1, eGap);
        ConsentScopeAuditPort customPort = new ConsentScopeAuditPort() {
            @Override
            public ConsentScopeAuditEntry append(
                    String auditId, String consentId, String clientId, String interactionId,
                    ConsentScopeEnforcementDecision.Outcome outcome, String reasonCode,
                    String requestedScope, String grantedScope, Instant recordedAt
            ) {
                return e1;
            }

            @Override
            public List<ConsentScopeAuditEntry> findByConsentId(String consentId) {
                return gapped;
            }

            @Override
            public List<ConsentScopeAuditEntry> findAll() {
                return gapped;
            }

            @Override
            public boolean verifyChainIntegrity() {
                return false;
            }
        };
        assertEquals(2, customPort.retainedSize());
        ConsentScopeAuditPage customPage = customPort.query(
                new ConsentScopeAuditQuery("c-1", ConsentScopeEnforcementDecision.Outcome.GRANTED, "ix-1", 0L, 5),
                BASE_TIME);
        assertEquals(1, customPage.entries().size());
        ConsentScopeAuditVerificationReport gapReport = customPort.verifyIntegrityReport("c-1", BASE_TIME);
        assertFalse(gapReport.chainVerified());
        assertEquals(3L, gapReport.firstBrokenSequence());
        assertTrue(gapReport.failureDetail().contains("sequence"));

        // Empty custom port report
        ConsentScopeAuditPort emptyCustom = new ConsentScopeAuditPort() {
            @Override
            public ConsentScopeAuditEntry append(
                    String a, String c, String cl, String ix,
                    ConsentScopeEnforcementDecision.Outcome o, String r, String rs, String gs, Instant t
            ) {
                return e1;
            }

            @Override
            public List<ConsentScopeAuditEntry> findByConsentId(String consentId) {
                return List.of();
            }

            @Override
            public List<ConsentScopeAuditEntry> findAll() {
                return List.of();
            }

            @Override
            public boolean verifyChainIntegrity() {
                return true;
            }
        };
        assertTrue(emptyCustom.verifyIntegrityReport(null, BASE_TIME).chainVerified());
        assertTrue(emptyCustom.query(new ConsentScopeAuditQuery("c-1", null, null, null, 5), BASE_TIME)
                .entries().isEmpty());
    }

    @Test
    void enforcesAnchoredBoundedRetentionFilteredPaginationKillSwitchAndConstructorValidation() {
        Consent c1 = consentService.authorizeConsent(
                consentService.createConsent("accounts balances", Duration.ofHours(2)).consentId());
        Consent c2 = consentService.authorizeConsent(
                consentService.createConsent("accounts", Duration.ofHours(2)).consentId());
        ConsentTokenContext t1 = ConsentTokenContext.authenticated(
                "tpp-152", Set.of("accounts", "balances"), c1.consentId(), BASE_TIME.plusSeconds(1200), true);
        ConsentTokenContext t2 = ConsentTokenContext.authenticated(
                "tpp-152", Set.of("accounts", "balances"), c2.consentId(), BASE_TIME.plusSeconds(1200), true);

        // 1. Empty audit trail verification returns clean genesis report
        ConsentScopeAuditVerificationReport initial = service.verifyAuditTrail(c1.consentId());
        assertTrue(initial.chainVerified());
        assertEquals(0L, initial.totalEntriesVerified());
        assertEquals(ConsentScopeAuditEntry.GENESIS_HASH, initial.headHash());

        // 2. Write 40 entries (> maxEntries=32) across c1 (GRANTED) and c2 (DENIED)
        for (int i = 1; i <= 40; i++) {
            if (i % 4 == 0) {
                assertThrows(ConsentScopeEnforcementException.class, () ->
                        service.enforceScope(c2.consentId(), "balances", t2, "ix-deny-" + System.nanoTime(), 1L, VALID_TRACEPARENT, null));
            } else {
                service.enforceScope(c1.consentId(), "balances", t1, "ix-ok-" + i, 1L, VALID_TRACEPARENT, null);
            }
        }
        assertEquals(32, auditAdapter.retainedSize());
        assertTrue(service.verifyAuditIntegrity());

        ConsentScopeAuditVerificationReport anchored = service.verifyAuditTrail(c1.consentId(), VALID_TRACEPARENT);
        assertTrue(anchored.chainVerified());
        assertEquals(8L, anchored.anchorSequence());
        assertNotEquals(ConsentScopeAuditEntry.GENESIS_HASH, anchored.anchorPreviousHash());
        assertEquals(40L, anchored.headSequence());
        assertEquals(32L, anchored.totalEntriesVerified());
        assertEquals(24L, anchored.consentEntryCount());
        assertEquals(24L, anchored.grantedCount());
        assertEquals(0L, anchored.deniedCount());

        // 3. Cursor pagination & filtering
        ConsentScopeAuditPage page1 = service.queryAuditTrail(
                new ConsentScopeAuditQuery(c1.consentId(), ConsentScopeEnforcementDecision.Outcome.GRANTED, null, null, 5));
        assertEquals(5, page1.entries().size());
        assertEquals(24, page1.totalMatching());
        assertTrue(page1.truncated());
        long lastSeq = page1.entries().get(4).sequence();
        ConsentScopeAuditPage page2 = service.queryAuditTrail(
                new ConsentScopeAuditQuery(c1.consentId(), ConsentScopeEnforcementDecision.Outcome.GRANTED, null, lastSeq, 5),
                VALID_TRACEPARENT);
        assertEquals(5, page2.entries().size());
        assertTrue(page2.entries().get(0).sequence() > lastSeq);

        ConsentScopeAuditPage byIx = service.queryAuditTrail(
                new ConsentScopeAuditQuery(c1.consentId(), null, "ix-ok-39", null, 5), VALID_TRACEPARENT);
        assertEquals(1, byIx.entries().size());
        assertEquals("ix-ok-39", byIx.entries().get(0).interactionId());

        // Out-of-bounds query limit (> maxAuditQueryItems=10) fails closed
        assertThrows(IllegalArgumentException.class, () -> service.queryAuditTrail(
                new ConsentScopeAuditQuery(c1.consentId(), null, null, null, 11), VALID_TRACEPARENT));
        assertThrows(IllegalArgumentException.class, () -> service.queryAuditTrail(null, VALID_TRACEPARENT));

        // 4. Kill switch disabled -> query/verify throw 503 with traceparent, while enforcement still appends audit entries
        ConsentScopeEnforcementService disabledQueryService = new ConsentScopeEnforcementService(
                consentRepository, new InMemoryAispDataAdapter(), auditAdapter,
                new InMemoryConsentScopeObservabilityAdapter(), new InMemoryConsentScopeIdempotencyAdapter(64),
                Clock.fixed(BASE_TIME, ZoneOffset.UTC), true, 50, 0.50d, 4, true, Duration.ofMinutes(30), false,
                false, 10);
        EnforceConsentScopeUseCase.EnforcedScopeResult written =
                disabledQueryService.enforceScope(c1.consentId(), "accounts", t1, "ix-still-writes", 1L, VALID_TRACEPARENT, null);
        assertEquals(41L, written.auditEntry().sequence());

        ConsentAuditQueryDisabledException qDis = assertThrows(ConsentAuditQueryDisabledException.class, () ->
                disabledQueryService.queryAuditTrail(
                        new ConsentScopeAuditQuery(c1.consentId(), null, null, null, 5), VALID_TRACEPARENT));
        assertEquals(VALID_TRACEPARENT, qDis.traceparent());
        ConsentAuditQueryDisabledException vDis = assertThrows(ConsentAuditQueryDisabledException.class, () ->
                disabledQueryService.verifyAuditTrail(c1.consentId(), VALID_TRACEPARENT));
        assertEquals(VALID_TRACEPARENT, vDis.traceparent());

        // 5. Invalid maxAuditQueryItems constructor bounds fail fast
        assertThrows(IllegalArgumentException.class, () -> new ConsentScopeEnforcementService(
                consentRepository, new InMemoryAispDataAdapter(), auditAdapter,
                new InMemoryConsentScopeObservabilityAdapter(), new InMemoryConsentScopeIdempotencyAdapter(64),
                Clock.fixed(BASE_TIME, ZoneOffset.UTC), true, 50, 0.50d, 4, true, Duration.ofMinutes(30), false,
                true, 0));
        assertThrows(IllegalArgumentException.class, () -> new ConsentScopeEnforcementService(
                consentRepository, new InMemoryAispDataAdapter(), auditAdapter,
                new InMemoryConsentScopeObservabilityAdapter(), new InMemoryConsentScopeIdempotencyAdapter(64),
                Clock.fixed(BASE_TIME, ZoneOffset.UTC), true, 50, 0.50d, 4, true, Duration.ofMinutes(30), false,
                true, 501));
    }

    @Test
    void validatesTwelveFactorConsentAuditConfigAndZeroFilesystemScans() throws Exception {
        for (String rel : List.of(
                "src/main/java/com/xbank/opf/party/application/service/ConsentScopeEnforcementService.java",
                "src/main/java/com/xbank/opf/party/infrastructure/adapter/in/web/ConsentScopeEnforcementController.java",
                "src/main/java/com/xbank/opf/party/infrastructure/adapter/out/persistence/InMemoryConsentScopeAuditAdapter.java"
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
                        "opf.consent-audit.max-entries=0",
                        "opf.consent-audit.max-query-items=0"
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
                        "opf.consent-audit.query-enabled=true",
                        "opf.consent-audit.max-entries=2048",
                        "opf.consent-audit.max-query-items=25"
                )
                .run(ctx -> {
                    assertNull(ctx.getStartupFailure());
                    PartyModuleProperties props = ctx.getBean(PartyModuleProperties.class);
                    assertTrue(props.getConsentAudit().isQueryEnabled());
                    assertEquals(2048, props.getConsentAudit().getMaxEntries());
                    assertEquals(25, props.getConsentAudit().getMaxQueryItems());

                    PartyCapacityConfig capacityConfig = new PartyCapacityConfig();
                    ConsentScopeAuditPort wiredAuditPort = capacityConfig.consentScopeAuditPort(props);
                    EnforceConsentScopeUseCase wired = capacityConfig.enforceConsentScopeUseCase(
                            consentRepository,
                            new InMemoryAispDataAdapter(),
                            wiredAuditPort,
                            new InMemoryConsentScopeObservabilityAdapter(),
                            capacityConfig.consentScopeIdempotencyPort(props),
                            props
                    );
                    assertEquals(ConsentObservabilitySnapshot.HEALTH_HEALTHY,
                            wired.getObservabilityDiagnostics().healthStatus());
                    assertTrue(wired.verifyAuditTrail(null).chainVerified());
                });
    }

    @Configuration
    @EnableConfigurationProperties(PartyModuleProperties.class)
    static class PropsConfig {
    }
}
