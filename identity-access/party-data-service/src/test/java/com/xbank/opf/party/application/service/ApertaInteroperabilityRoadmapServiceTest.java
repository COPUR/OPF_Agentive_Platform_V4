package com.xbank.opf.party.application.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.xbank.opf.party.domain.model.ApertaDesignNote;
import com.xbank.opf.party.domain.model.ApertaDesignNoteCommand;
import com.xbank.opf.party.domain.model.ApertaExtensionDimension;
import com.xbank.opf.party.domain.model.ApertaExtensionMapping;
import com.xbank.opf.party.domain.model.ApertaImplementationReadinessDecision;
import com.xbank.opf.party.domain.model.ApertaRefinementCommand;
import com.xbank.opf.party.domain.model.ApertaRoadmapAuditRecord;
import com.xbank.opf.party.domain.model.ApertaRoadmapException;
import com.xbank.opf.party.domain.model.ApertaRoadmapPolicy;
import com.xbank.opf.party.domain.model.ApertaSpecificationStatus;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryApertaDesignNoteStoreAdapter;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryApertaRoadmapAuditAdapter;
import com.xbank.opf.party.infrastructure.config.PartyModuleProperties;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.context.properties.bind.validation.BindValidationException;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.validation.autoconfigure.ValidationAutoConfiguration;
import org.springframework.context.annotation.Configuration;

/**
 * OPF-77 unit, concurrency, config fail-fast, and I/O budget tests for Project Aperta
 * cross-border Open Finance interoperability roadmap governance.
 */
class ApertaInteroperabilityRoadmapServiceTest {

    private static final Instant FIXED_NOW = Instant.parse("2027-01-01T02:20:00Z");
    private static final String CBUAE_SOURCE_URL =
            "https://centralbank.ae/en/news-and-publications/publications/cbuae-annual-reports/central-bank-annual-report-2025/";
    private static final String VALID_SPEC_SHA256 =
            "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855";

    @Configuration
    @EnableConfigurationProperties(PartyModuleProperties.class)
    static class PropertiesTestConfig {
    }

    private InMemoryApertaDesignNoteStoreAdapter noteStore;
    private InMemoryApertaRoadmapAuditAdapter auditAdapter;
    private ApertaInteroperabilityRoadmapService service;

    @BeforeEach
    void setUp() {
        noteStore = new InMemoryApertaDesignNoteStoreAdapter();
        auditAdapter = new InMemoryApertaRoadmapAuditAdapter();
        ApertaRoadmapPolicy policy = new ApertaRoadmapPolicy(
                true,
                ApertaSpecificationStatus.ANNOUNCED_NO_PUBLIC_TECHNICAL_SPEC,
                false,
                "",
                "",
                Set.of("AE-CBUAE", "HK-HKMA", "GB-FCA", "BR-BCB"),
                50
        );
        service = new ApertaInteroperabilityRoadmapService(
                policy,
                noteStore,
                auditAdapter,
                Clock.fixed(FIXED_NOW, ZoneOffset.UTC)
        );
    }

    private static List<ApertaExtensionMapping> validMappings() {
        return List.of(
                new ApertaExtensionMapping(
                        ApertaExtensionDimension.CONSENT,
                        "Cross-border purpose codes, jurisdiction-specific consent TTLs, and instant federated revocation across UAE Nebras and overseas hubs",
                        "identity-access/party-data-service :: ManageConsentUseCase & EnforceConsentScopeUseCase",
                        "Introduce CrossBorderConsentFederationPort and foreign jurisdiction metadata without mutating domestic ConsentRepositoryPort contracts",
                        "BIAN Customer Agreement / Consent Control Record (Initiate, Retrieve, Control)"
                ),
                new ApertaExtensionMapping(
                        ApertaExtensionDimension.IDENTITY,
                        "GLEIF LEI / vLEI organizational credentials for SME KYC/KYB and OpenID Federation trust chains across national directories",
                        "identity-access/party-data-service :: ManageTrustFrameworkDcrUseCase & SoftwareStatementVerifierPort",
                        "Add VerifiableLeiTrustAnchorPort alongside Nebras SSA verifier while keeping five-family JWT/mTLS RBAC intact",
                        "BIAN Party Authentication & Directory Entry Control Record (Execute, Retrieve)"
                ),
                new ApertaExtensionMapping(
                        ApertaExtensionDimension.PAYMENT_INITIATION,
                        "Cross-border FX quote locking, trade-finance settlement windows, and multi-currency ISO 20022 clearing finality",
                        "identity-access/party-data-service :: BindPaymentInitiationConsentUseCase & ManageFxRemittanceUseCase + mediator-layer Outbox/Saga",
                        "Coordinate cross-border PISP via Transactional Outbox and Temporal compensating Saga into anti-corruption-layer BaaS payment adapters",
                        "BIAN Payment Initiation & Cross-Border Payment Order Control Record (Initiate, Execute, Notify)"
                )
        );
    }

    @Test
    void registersDesignNoteMappingConsentIdentityAndPaymentInitiationWithSha256HashChainedAudit() {
        ApertaDesignNote note = service.registerDesignNote(new ApertaDesignNoteCommand(
                "idem-aperta-001",
                "OPF-77",
                "Project Aperta Cross-Border Interoperability Design Note",
                CBUAE_SOURCE_URL,
                Set.of("AE-CBUAE", "HK-HKMA", "GB-FCA", "BR-BCB"),
                validMappings(),
                "business-architect",
                "corr-aperta-001"
        ));

        assertThat(note.noteId()).startsWith("aperta-dn-");
        assertThat(note.cardId()).isEqualTo("OPF-77");
        assertThat(note.specificationStatus()).isEqualTo(ApertaSpecificationStatus.ANNOUNCED_NO_PUBLIC_TECHNICAL_SPEC);
        assertThat(note.implementationAuthorized()).isFalse();
        assertThat(note.idempotentReplay()).isFalse();
        assertThat(note.mappings()).hasSize(3);
        assertThat(note.auditHash()).hasSize(64);
        assertThat(service.verifyAuditIntegrity()).isTrue();
        assertThat(service.listDesignNotes(10)).hasSize(1);
    }

    @Test
    void replaysIdenticalDesignNoteIdempotentlyAndRejectsMismatchedPayloadOnSameIdempotencyKey() {
        ApertaDesignNoteCommand firstCmd = new ApertaDesignNoteCommand(
                "idem-aperta-dup-001",
                "OPF-77",
                "Project Aperta Cross-Border Interoperability Design Note",
                CBUAE_SOURCE_URL,
                Set.of("AE-CBUAE", "HK-HKMA"),
                validMappings(),
                "opf-chief",
                "corr-1"
        );

        ApertaDesignNote first = service.registerDesignNote(firstCmd);
        int auditAfterFirst = service.getAuditTrail(50).size();

        ApertaDesignNote replay = service.registerDesignNote(firstCmd);
        assertThat(replay.idempotentReplay()).isTrue();
        assertThat(replay.noteId()).isEqualTo(first.noteId());
        assertThat(service.getAuditTrail(50)).hasSize(auditAfterFirst);

        ApertaDesignNoteCommand conflictingCmd = new ApertaDesignNoteCommand(
                "idem-aperta-dup-001",
                "OPF-77",
                "Tampered Title On Same Idempotency Key",
                CBUAE_SOURCE_URL,
                Set.of("AE-CBUAE", "HK-HKMA"),
                validMappings(),
                "opf-chief",
                "corr-2"
        );

        assertThatThrownBy(() -> service.registerDesignNote(conflictingCmd))
                .isInstanceOf(ApertaRoadmapException.class)
                .satisfies(ex -> {
                    ApertaRoadmapException are = (ApertaRoadmapException) ex;
                    assertThat(are.errorCode()).isEqualTo("IDEMPOTENCY_KEY_PAYLOAD_CONFLICT");
                    assertThat(are.httpStatus()).isEqualTo(409);
                });
    }

    @Test
    void rejectsIncompleteMappingsNonHttpsSourceMissingIdempotencyKeyAndUnknownJurisdictionsFailClosed() {
        // 1. Missing Idempotency-Key
        assertThatThrownBy(() -> service.registerDesignNote(new ApertaDesignNoteCommand(
                " ",
                "OPF-77",
                "Aperta Note",
                CBUAE_SOURCE_URL,
                Set.of("AE-CBUAE"),
                validMappings(),
                "opf-chief",
                "corr-missing-idem"
        )))
                .isInstanceOf(ApertaRoadmapException.class)
                .extracting("errorCode")
                .isEqualTo("MISSING_IDEMPOTENCY_KEY");

        // 2. Missing PAYMENT_INITIATION mapping
        List<ApertaExtensionMapping> twoOnly = validMappings().subList(0, 2);
        assertThatThrownBy(() -> service.registerDesignNote(new ApertaDesignNoteCommand(
                "idem-missing-dim",
                "OPF-77",
                "Aperta Note",
                CBUAE_SOURCE_URL,
                Set.of("AE-CBUAE"),
                twoOnly,
                "opf-chief",
                "corr-missing-dim"
        )))
                .isInstanceOf(ApertaRoadmapException.class)
                .extracting("errorCode")
                .isEqualTo("INCOMPLETE_EXTENSION_POINT_MAPPING");

        // 3. Non-HTTPS source URL
        assertThatThrownBy(() -> service.registerDesignNote(new ApertaDesignNoteCommand(
                "idem-http-source",
                "OPF-77",
                "Aperta Note",
                "http://insecure.example/aperta",
                Set.of("AE-CBUAE"),
                validMappings(),
                "opf-chief",
                "corr-insecure-url"
        )))
                .isInstanceOf(ApertaRoadmapException.class)
                .extracting("errorCode")
                .isEqualTo("INVALID_SOURCE_PUBLICATION_URL");

        // 4. Unconfigured / disallowed participant jurisdiction
        assertThatThrownBy(() -> service.registerDesignNote(new ApertaDesignNoteCommand(
                "idem-bad-jurisdiction",
                "OPF-77",
                "Aperta Note",
                CBUAE_SOURCE_URL,
                Set.of("AE-CBUAE", "XX-UNKNOWN"),
                validMappings(),
                "opf-chief",
                "corr-bad-jur"
        )))
                .isInstanceOf(ApertaRoadmapException.class)
                .extracting("errorCode")
                .isEqualTo("UNSUPPORTED_APERTA_JURISDICTION");

        // Zero design notes persisted across all failed validations
        assertThat(service.listDesignNotes(50)).isEmpty();
        assertThat(service.verifyAuditIntegrity()).isTrue();
    }

    @Test
    void enforcesNoPublicTechnicalSpecificationNoImplementationGateAndAllowsRatifiedSpecificationOnlyWhenConfigured() {
        // 1. Refinement without requesting implementation succeeds in DESIGN_NOTE_ONLY state
        ApertaImplementationReadinessDecision designOnly = service.evaluateRefinement(new ApertaRefinementCommand(
                "idem-refine-001",
                "OPF-77",
                false,
                "",
                "",
                "business-architect",
                "corr-refine-001"
        ));
        assertThat(designOnly.implementationPermitted()).isFalse();
        assertThat(designOnly.decisionCode()).isEqualTo("DESIGN_NOTE_ONLY_NO_PUBLIC_SPEC");

        // 2. Refinement requesting runtime implementation when no public technical spec exists fails closed (409)
        assertThatThrownBy(() -> service.evaluateRefinement(new ApertaRefinementCommand(
                "idem-refine-002",
                "OPF-77",
                true,
                "",
                "",
                "opf-chief",
                "corr-refine-002"
        )))
                .isInstanceOf(ApertaRoadmapException.class)
                .satisfies(ex -> {
                    ApertaRoadmapException are = (ApertaRoadmapException) ex;
                    assertThat(are.errorCode()).isEqualTo("SPECIFICATION_REQUIRED_BEFORE_IMPLEMENTATION");
                    assertThat(are.httpStatus()).isEqualTo(409);
                });

        // 3. Even if caller passes a spec URI in request, if policy status is ANNOUNCED_NO_PUBLIC_TECHNICAL_SPEC, fail closed
        assertThatThrownBy(() -> service.evaluateRefinement(new ApertaRefinementCommand(
                "idem-refine-003",
                "OPF-77",
                true,
                "https://specs.bis.org/aperta/v1.0/openapi.yaml",
                VALID_SPEC_SHA256,
                "opf-chief",
                "corr-refine-003"
        )))
                .isInstanceOf(ApertaRoadmapException.class)
                .extracting("errorCode")
                .isEqualTo("SPECIFICATION_REQUIRED_BEFORE_IMPLEMENTATION");

        // 4. When policy is RATIFIED_PUBLIC_TECHNICAL_SPEC + implementationEnabled=true + matching spec URI & SHA-256 + registered design note
        ApertaRoadmapPolicy ratifiedPolicy = new ApertaRoadmapPolicy(
                true,
                ApertaSpecificationStatus.RATIFIED_PUBLIC_TECHNICAL_SPEC,
                true,
                "https://specs.bis.org/aperta/v1.0/openapi.yaml",
                VALID_SPEC_SHA256,
                Set.of("AE-CBUAE", "HK-HKMA"),
                50
        );
        ApertaInteroperabilityRoadmapService ratifiedService = new ApertaInteroperabilityRoadmapService(
                ratifiedPolicy,
                new InMemoryApertaDesignNoteStoreAdapter(),
                new InMemoryApertaRoadmapAuditAdapter(),
                Clock.fixed(FIXED_NOW, ZoneOffset.UTC)
        );

        // Still fails if no design note was registered first
        assertThatThrownBy(() -> ratifiedService.evaluateRefinement(new ApertaRefinementCommand(
                "idem-ratified-no-dn",
                "OPF-77",
                true,
                "https://specs.bis.org/aperta/v1.0/openapi.yaml",
                VALID_SPEC_SHA256,
                "opf-chief",
                "corr-ratified-no-dn"
        )))
                .isInstanceOf(ApertaRoadmapException.class)
                .extracting("errorCode")
                .isEqualTo("DESIGN_NOTE_REQUIRED_BEFORE_IMPLEMENTATION");

        // Register design note, then evaluate refinement -> implementation permitted
        ratifiedService.registerDesignNote(new ApertaDesignNoteCommand(
                "idem-ratified-dn",
                "OPF-77",
                "Ratified Aperta Design Note",
                CBUAE_SOURCE_URL,
                Set.of("AE-CBUAE", "HK-HKMA"),
                validMappings(),
                "opf-chief",
                "corr-ratified-dn"
        ));
        ApertaImplementationReadinessDecision permitted = ratifiedService.evaluateRefinement(new ApertaRefinementCommand(
                "idem-ratified-ok",
                "OPF-77",
                true,
                "https://specs.bis.org/aperta/v1.0/openapi.yaml",
                VALID_SPEC_SHA256,
                "opf-chief",
                "corr-ratified-ok"
        ));
        assertThat(permitted.implementationPermitted()).isTrue();
        assertThat(permitted.decisionCode()).isEqualTo("IMPLEMENTATION_PERMITTED_WITH_RATIFIED_SPEC");
    }

    @Test
    void enforcesFeatureKillSwitchBoundedQueriesLatencyBudgetNoFilesystemScansAndConcurrentHashChainSafety() throws Exception {
        // 1. Kill switch fail-closed (503)
        ApertaInteroperabilityRoadmapService disabledSvc = new ApertaInteroperabilityRoadmapService(
                new ApertaRoadmapPolicy(
                        false,
                        ApertaSpecificationStatus.ANNOUNCED_NO_PUBLIC_TECHNICAL_SPEC,
                        false,
                        "",
                        "",
                        Set.of("AE-CBUAE"),
                        10
                ),
                new InMemoryApertaDesignNoteStoreAdapter(),
                new InMemoryApertaRoadmapAuditAdapter(),
                Clock.fixed(FIXED_NOW, ZoneOffset.UTC)
        );
        assertThatThrownBy(() -> disabledSvc.registerDesignNote(new ApertaDesignNoteCommand(
                "idem-disabled",
                "OPF-77",
                "Disabled Note",
                CBUAE_SOURCE_URL,
                Set.of("AE-CBUAE"),
                validMappings(),
                "opf-chief",
                "corr-disabled"
        )))
                .isInstanceOf(ApertaRoadmapException.class)
                .satisfies(ex -> {
                    ApertaRoadmapException are = (ApertaRoadmapException) ex;
                    assertThat(are.errorCode()).isEqualTo("APERTA_ROADMAP_FEATURE_DISABLED");
                    assertThat(are.httpStatus()).isEqualTo(503);
                });

        // 2. Concurrent submissions maintain linearizable SHA-256 hash chain and bounded max-items
        ApertaInteroperabilityRoadmapService boundedSvc = new ApertaInteroperabilityRoadmapService(
                new ApertaRoadmapPolicy(
                        true,
                        ApertaSpecificationStatus.ANNOUNCED_NO_PUBLIC_TECHNICAL_SPEC,
                        false,
                        "",
                        "",
                        Set.of("AE-CBUAE", "HK-HKMA"),
                        5
                ),
                new InMemoryApertaDesignNoteStoreAdapter(),
                new InMemoryApertaRoadmapAuditAdapter(),
                Clock.fixed(FIXED_NOW, ZoneOffset.UTC)
        );

        ExecutorService pool = Executors.newFixedThreadPool(8);
        try {
            List<Callable<ApertaDesignNote>> tasks = new ArrayList<>();
            for (int i = 0; i < 12; i++) {
                final int idx = i;
                tasks.add(() -> boundedSvc.registerDesignNote(new ApertaDesignNoteCommand(
                        "idem-conc-" + idx,
                        "OPF-77",
                        "Aperta Concurrent Note " + idx,
                        CBUAE_SOURCE_URL,
                        Set.of("AE-CBUAE", "HK-HKMA"),
                        validMappings(),
                        "opf-chief",
                        "corr-conc-" + idx
                )));
            }
            for (Future<ApertaDesignNote> f : pool.invokeAll(tasks)) {
                assertThat(f.get().auditHash()).hasSize(64);
            }
        } finally {
            pool.shutdownNow();
        }

        long startMs = System.currentTimeMillis();
        assertThat(boundedSvc.listDesignNotes(100)).hasSize(5);
        List<ApertaRoadmapAuditRecord> boundedTrail = boundedSvc.getAuditTrail(100);
        assertThat(boundedTrail).hasSize(5);
        assertThat(boundedSvc.verifyAuditIntegrity()).isTrue();
        long elapsedMs = System.currentTimeMillis() - startMs;
        assertThat(elapsedMs).isLessThanOrEqualTo(250L);

        // 3. Static I/O budget gate: zero unbounded filesystem scans in service or controller
        assertNoUnboundedFilesystemScans();
    }

    @Test
    void validatesPartyModulePropertiesApertaConfigFailFastOnInvalidImplementationFlags() {
        ApplicationContextRunner runner = new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(ValidationAutoConfiguration.class))
                .withUserConfiguration(PropertiesTestConfig.class);

        // 1. Default safe announced mode starts cleanly
        runner.run(ctx -> {
            assertThat(ctx).hasNotFailed();
            PartyModuleProperties props = ctx.getBean(PartyModuleProperties.class);
            assertThat(props.getApertaRoadmap().isEnabled()).isTrue();
            assertThat(props.getApertaRoadmap().isImplementationEnabled()).isFalse();
            assertThat(props.getApertaRoadmap().getSpecificationStatus())
                    .isEqualTo(ApertaSpecificationStatus.ANNOUNCED_NO_PUBLIC_TECHNICAL_SPEC);
        });

        // 2. Enabling implementation while status is ANNOUNCED_NO_PUBLIC_TECHNICAL_SPEC fails startup
        runner.withPropertyValues(
                "opf.aperta-roadmap.enabled=true",
                "opf.aperta-roadmap.specification-status=ANNOUNCED_NO_PUBLIC_TECHNICAL_SPEC",
                "opf.aperta-roadmap.implementation-enabled=true",
                "opf.aperta-roadmap.public-specification-uri=https://specs.bis.org/aperta/v1.yaml",
                "opf.aperta-roadmap.public-specification-sha256=" + VALID_SPEC_SHA256
        ).run(ctx -> {
            assertThat(ctx).hasFailed();
            assertThat(ctx.getStartupFailure()).hasRootCauseInstanceOf(BindValidationException.class);
        });

        // 3. Ratified status without HTTPS specification URI or valid 64-hex SHA-256 fails startup
        runner.withPropertyValues(
                "opf.aperta-roadmap.enabled=true",
                "opf.aperta-roadmap.specification-status=RATIFIED_PUBLIC_TECHNICAL_SPEC",
                "opf.aperta-roadmap.implementation-enabled=true",
                "opf.aperta-roadmap.public-specification-uri=http://insecure.spec/aperta.yaml",
                "opf.aperta-roadmap.public-specification-sha256=not-a-sha256"
        ).run(ctx -> {
            assertThat(ctx).hasFailed();
            assertThat(ctx.getStartupFailure()).hasRootCauseInstanceOf(BindValidationException.class);
        });
    }

    private static void assertNoUnboundedFilesystemScans() throws IOException {
        Path base = Path.of("src/main/java/com/xbank/opf/party");
        if (!Files.isDirectory(base)) {
            base = Path.of("identity-access/party-data-service/src/main/java/com/xbank/opf/party");
        }
        Path svc = base.resolve("application/service/ApertaInteroperabilityRoadmapService.java");
        Path ctrl = base.resolve("infrastructure/adapter/in/web/ApertaInteroperabilityRoadmapController.java");
        assertThat(Files.readString(svc)).doesNotContain("Files.walk", "Files.list", "java.io.File");
        assertThat(Files.readString(ctrl)).doesNotContain("Files.walk", "Files.list", "java.io.File");
    }
}
