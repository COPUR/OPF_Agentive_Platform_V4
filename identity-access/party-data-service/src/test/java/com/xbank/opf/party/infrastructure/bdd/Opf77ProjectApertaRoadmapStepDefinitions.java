package com.xbank.opf.party.infrastructure.bdd;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.xbank.opf.party.application.service.ApertaInteroperabilityRoadmapService;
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
import io.cucumber.java.en.Given;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Set;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.context.properties.bind.validation.BindValidationException;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.validation.autoconfigure.ValidationAutoConfiguration;
import org.springframework.context.annotation.Configuration;

/**
 * Executable BDD step definitions backing {@code features/backlog/opf_77.feature} (OPF-77).
 */
public class Opf77ProjectApertaRoadmapStepDefinitions {

    private static final Instant FIXED_NOW = Instant.parse("2027-01-01T02:15:00Z");
    private static final String CBUAE_SOURCE_URL =
            "https://centralbank.ae/en/news-and-publications/publications/cbuae-annual-reports/central-bank-annual-report-2025/";

    @Configuration
    @EnableConfigurationProperties(PartyModuleProperties.class)
    static class ApertaPropertiesTestConfig {
    }

    private InMemoryApertaDesignNoteStoreAdapter noteStore;
    private InMemoryApertaRoadmapAuditAdapter auditAdapter;
    private ApertaInteroperabilityRoadmapService roadmapService;
    private ApertaDesignNote registeredNote;
    private ApertaDesignNote replayedNote;
    private ApertaDesignNoteCommand pendingNoteCommand;
    private ApertaRefinementCommand pendingRefinementCommand;
    private ApertaImplementationReadinessDecision lastReadinessDecision;
    private ApertaRoadmapException lastRoadmapException;
    private int auditCountAfterFirstWrite;
    private Throwable startupValidationFailure;

    private void initAnnouncedService() {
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
        roadmapService = new ApertaInteroperabilityRoadmapService(
                policy,
                noteStore,
                auditAdapter,
                Clock.fixed(FIXED_NOW, ZoneOffset.UTC)
        );
        registeredNote = null;
        replayedNote = null;
        pendingNoteCommand = null;
        pendingRefinementCommand = null;
        lastReadinessDecision = null;
        lastRoadmapException = null;
    }

    private static List<ApertaExtensionMapping> canonicalMappings() {
        return List.of(
                new ApertaExtensionMapping(
                        ApertaExtensionDimension.CONSENT,
                        "Jurisdiction-specific domestic consent lifecycles, purpose codes, and revocation semantics across UAE Nebras, UK FCA, HKMA, and BCB",
                        "identity-access/party-data-service :: ManageConsentUseCase & EnforceConsentScopeUseCase",
                        "Extend Consent domain metadata via CrossBorderConsentFederationPort without coupling domestic ConsentRepositoryPort schemas",
                        "BIAN Customer Agreement / Consent Control Record (Initiate, Retrieve, Control)"
                ),
                new ApertaExtensionMapping(
                        ApertaExtensionDimension.IDENTITY,
                        "Disparate national trust directories, GLEIF LEI / vLEI organizational credentials for SME KYC/KYB, and OpenID Federation trust chains",
                        "identity-access/party-data-service :: ManageTrustFrameworkDcrUseCase & SoftwareStatementVerifierPort",
                        "Add VerifiableLeiTrustAnchorPort alongside UAE Nebras Trust Framework SSA verification while preserving five-family RBAC",
                        "BIAN Party Authentication & Directory Entry Control Record (Execute, Retrieve)"
                ),
                new ApertaExtensionMapping(
                        ApertaExtensionDimension.PAYMENT_INITIATION,
                        "Cross-border FX quotes, trade-finance settlement rails, multi-currency finality, and heterogeneous ISO 20022 clearing cut-offs",
                        "identity-access/party-data-service :: BindPaymentInitiationConsentUseCase & ManageFxRemittanceUseCase + mediator-layer Outbox/Saga",
                        "Route cross-border PISP intents via Transactional Outbox and compensating Temporal Saga to typed anti-corruption-layer BaaS ports",
                        "BIAN Payment Initiation & Cross-Border Payment Order Control Record (Initiate, Execute, Notify)"
                )
        );
    }

    @Given("^the OPF repository COPUR/OPF_Agentive_Platform_V4 at main for OPF-77$")
    public void givenOpfRepositoryAtMainForOpf77() {
        initAnnouncedService();
    }

    @When("the OPF-77 change for {string} is applied")
    public void whenChangeForCardIsApplied(String cardTitle) {
        assertTrue(cardTitle.contains("Project Aperta"));
        registeredNote = roadmapService.registerDesignNote(new ApertaDesignNoteCommand(
                "idem-opf77-card-happy",
                "OPF-77",
                "Project Aperta Cross-Border Open Finance Interoperability Roadmap Design Note",
                CBUAE_SOURCE_URL,
                Set.of("AE-CBUAE", "HK-HKMA", "GB-FCA", "BR-BCB"),
                canonicalMappings(),
                "opf-chief",
                "corr-opf77-card-happy"
        ));
        lastReadinessDecision = roadmapService.evaluateRefinement(new ApertaRefinementCommand(
                "idem-opf77-refine-design-only",
                "OPF-77",
                false,
                "",
                "",
                "opf-chief",
                "corr-opf77-refine-design-only"
        ));
    }

    @Then("the acceptance checks for OPF-77 pass and a pull request to main is opened")
    public void thenAcceptanceChecksForOpf77Pass() {
        assertNotNull(registeredNote);
        assertEquals(3, registeredNote.mappings().size());
        assertFalse(registeredNote.implementationAuthorized());
        assertNotNull(lastReadinessDecision);
        assertFalse(lastReadinessDecision.implementationPermitted());
        assertEquals("DESIGN_NOTE_ONLY_NO_PUBLIC_SPEC", lastReadinessDecision.decisionCode());
        assertTrue(roadmapService.verifyAuditIntegrity());
    }

    @Given("an OPF-77 input that violates the rules of {string}")
    public void givenInputViolatingCard(String cardTitle) {
        assertTrue(cardTitle.contains("Project Aperta"));
        initAnnouncedService();
        pendingRefinementCommand = new ApertaRefinementCommand(
                "idem-opf77-card-neg",
                "OPF-77",
                true,
                "",
                "",
                "opf-chief",
                "corr-opf77-card-neg"
        );
    }

    @When("the OPF-77 change handles that input")
    public void whenChangeHandlesInput() {
        try {
            roadmapService.evaluateRefinement(pendingRefinementCommand);
        } catch (ApertaRoadmapException ex) {
            lastRoadmapException = ex;
        }
    }

    @Then("the OPF-77 input is rejected with an explicit error and no partial state is written")
    public void thenViolatingInputIsRejected() {
        assertNotNull(lastRoadmapException);
        assertEquals("SPECIFICATION_REQUIRED_BEFORE_IMPLEMENTATION", lastRoadmapException.errorCode());
        assertEquals(409, lastRoadmapException.httpStatus());
        assertTrue(noteStore.findAll(10).isEmpty());
        assertTrue(roadmapService.verifyAuditIntegrity());
    }

    @Given("the change for OPF-77 was already applied")
    public void givenChangeForOpf77AlreadyApplied() {
        initAnnouncedService();
        registeredNote = roadmapService.registerDesignNote(new ApertaDesignNoteCommand(
                "idem-opf77-card-idem",
                "OPF-77",
                "Project Aperta Cross-Border Open Finance Interoperability Roadmap Design Note",
                CBUAE_SOURCE_URL,
                Set.of("AE-CBUAE", "HK-HKMA"),
                canonicalMappings(),
                "opf-chief",
                "corr-opf77-idem-1"
        ));
        auditCountAfterFirstWrite = roadmapService.getAuditTrail(50).size();
    }

    @When("the same OPF-77 operation runs again")
    public void whenSameOperationRunsAgainForOpf77() {
        replayedNote = roadmapService.registerDesignNote(new ApertaDesignNoteCommand(
                "idem-opf77-card-idem",
                "OPF-77",
                "Project Aperta Cross-Border Open Finance Interoperability Roadmap Design Note",
                CBUAE_SOURCE_URL,
                Set.of("AE-CBUAE", "HK-HKMA"),
                canonicalMappings(),
                "opf-chief",
                "corr-opf77-idem-2"
        ));
    }

    @Then("the OPF-77 result is unchanged and no duplicate record, file or pull request is created")
    public void thenResultUnchangedForOpf77() {
        assertNotNull(registeredNote);
        assertNotNull(replayedNote);
        assertFalse(registeredNote.idempotentReplay());
        assertTrue(replayedNote.idempotentReplay());
        assertEquals(registeredNote.noteId(), replayedNote.noteId());
        assertEquals(1, noteStore.findAll(50).size());
        assertEquals(auditCountAfterFirstWrite, roadmapService.getAuditTrail(50).size());
    }

    @Given("the published BIS Innovation Hub and CBUAE Project Aperta findings")
    public void givenPublishedApertaFindings() {
        initAnnouncedService();
    }

    @When("a Project Aperta design note is registered with idempotency key {string}")
    public void whenDesignNoteRegisteredWithKey(String idempotencyKey) {
        registeredNote = roadmapService.registerDesignNote(new ApertaDesignNoteCommand(
                idempotencyKey,
                "OPF-77",
                "Project Aperta Cross-Border Open Finance Interoperability Design Note",
                CBUAE_SOURCE_URL,
                Set.of("AE-CBUAE", "HK-HKMA", "GB-FCA", "BR-BCB"),
                canonicalMappings(),
                "business-architect",
                "corr-aperta-design-001"
        ));
    }

    @Then("it maps cross-border {string}, {string} and {string} differences to verified OPF extension points with a SHA-256 audit entry")
    public void thenMapsAllThreeDimensionsWithSha256Audit(String dim1, String dim2, String dim3) {
        assertNotNull(registeredNote);
        Set<String> mapped = registeredNote.mappings().stream()
                .map(m -> m.dimension().name())
                .collect(java.util.stream.Collectors.toSet());
        assertTrue(mapped.containsAll(Set.of(dim1, dim2, dim3)));
        assertFalse(registeredNote.implementationAuthorized());
        assertEquals(64, registeredNote.auditHash().length());
        assertTrue(roadmapService.verifyAuditIntegrity());
    }

    @Given("no public technical specification exists for Project Aperta cross-border protocol")
    public void givenNoPublicTechnicalSpecExists() {
        initAnnouncedService();
    }

    @When("the Project Aperta card is refined to start cross-border runtime implementation")
    public void whenCardRefinedToStartImplementation() {
        try {
            roadmapService.evaluateRefinement(new ApertaRefinementCommand(
                    "idem-aperta-refine-impl",
                    "OPF-77",
                    true,
                    "",
                    "",
                    "opf-chief",
                    "corr-aperta-refine-impl"
            ));
        } catch (ApertaRoadmapException ex) {
            lastRoadmapException = ex;
        }
    }

    @Then("no implementation is started without a specification and the request is rejected fail-closed with {string}")
    public void thenNoImplementationStartedFailClosed(String expectedCode) {
        assertNotNull(lastRoadmapException);
        assertEquals(expectedCode, lastRoadmapException.errorCode());
        assertEquals(409, lastRoadmapException.httpStatus());
        List<ApertaRoadmapAuditRecord> trail = roadmapService.getAuditTrail(10);
        assertEquals(1, trail.size());
        assertEquals(ApertaRoadmapAuditRecord.Outcome.BLOCKED, trail.getFirst().outcome());
    }

    @Given("a Project Aperta design note submission missing the {string} extension mapping")
    public void givenDesignNoteMissingDimension(String missingDimension) {
        initAnnouncedService();
        List<ApertaExtensionMapping> partial = canonicalMappings().stream()
                .filter(m -> !m.dimension().name().equals(missingDimension))
                .toList();
        pendingNoteCommand = new ApertaDesignNoteCommand(
                "idem-aperta-incomplete-001",
                "OPF-77",
                "Incomplete Aperta Design Note",
                CBUAE_SOURCE_URL,
                Set.of("AE-CBUAE", "HK-HKMA"),
                partial,
                "opf-chief",
                "corr-aperta-incomplete"
        );
    }

    @When("the design note is evaluated by the Aperta roadmap governance service")
    public void whenIncompleteDesignNoteEvaluated() {
        try {
            roadmapService.registerDesignNote(pendingNoteCommand);
        } catch (ApertaRoadmapException ex) {
            lastRoadmapException = ex;
        }
    }

    @Then("it is rejected with {string} and zero design-note state is persisted")
    public void thenRejectedWithZeroPersistedState(String expectedErrorCode) {
        assertNotNull(lastRoadmapException);
        assertEquals(expectedErrorCode, lastRoadmapException.errorCode());
        assertEquals(400, lastRoadmapException.httpStatus());
        assertTrue(noteStore.findAll(10).isEmpty());
    }

    @Given("per-environment Project Aperta roadmap configuration")
    public void givenPerEnvironmentApertaConfig() {
        startupValidationFailure = null;
    }

    @When("cross-border runtime implementation is enabled without a ratified specification URI and SHA-256 digest")
    public void whenImplementationEnabledWithoutRatifiedSpec() {
        new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(ValidationAutoConfiguration.class))
                .withUserConfiguration(ApertaPropertiesTestConfig.class)
                .withPropertyValues(
                        "opf.aperta-roadmap.enabled=true",
                        "opf.aperta-roadmap.specification-status=ANNOUNCED_NO_PUBLIC_TECHNICAL_SPEC",
                        "opf.aperta-roadmap.implementation-enabled=true",
                        "opf.aperta-roadmap.public-specification-uri=",
                        "opf.aperta-roadmap.public-specification-sha256="
                )
                .run(ctx -> startupValidationFailure = ctx.getStartupFailure());
    }

    @Then("the single validated Aperta config loader refuses to start with a validation failure")
    public void thenApertaConfigLoaderRefusesToStart() {
        assertNotNull(startupValidationFailure, "Expected startup failure when implementation-enabled=true without spec");
        Throwable root = startupValidationFailure;
        while (root.getCause() != null) {
            root = root.getCause();
        }
        assertInstanceOf(BindValidationException.class, root);
    }

    @Given("a Project Aperta design note was registered with idempotency key {string}")
    public void givenDesignNoteWasRegisteredWithKey(String idempotencyKey) {
        initAnnouncedService();
        registeredNote = roadmapService.registerDesignNote(new ApertaDesignNoteCommand(
                idempotencyKey,
                "OPF-77",
                "Project Aperta Cross-Border Interoperability Design Note",
                CBUAE_SOURCE_URL,
                Set.of("AE-CBUAE", "HK-HKMA", "GB-FCA", "BR-BCB"),
                canonicalMappings(),
                "opf-chief",
                "corr-aperta-replay-1"
        ));
        auditCountAfterFirstWrite = roadmapService.getAuditTrail(50).size();
    }

    @When("the identical Project Aperta design note registration is replayed with {string}")
    public void whenIdenticalDesignNoteReplayed(String idempotencyKey) {
        replayedNote = roadmapService.registerDesignNote(new ApertaDesignNoteCommand(
                idempotencyKey,
                "OPF-77",
                "Project Aperta Cross-Border Interoperability Design Note",
                CBUAE_SOURCE_URL,
                Set.of("AE-CBUAE", "HK-HKMA", "GB-FCA", "BR-BCB"),
                canonicalMappings(),
                "opf-chief",
                "corr-aperta-replay-2"
        ));
    }

    @Then("the original design note is returned marked as an idempotent replay with zero duplicate records or audit entries")
    public void thenOriginalNoteReturnedAsReplay() {
        assertNotNull(registeredNote);
        assertNotNull(replayedNote);
        assertFalse(registeredNote.idempotentReplay());
        assertTrue(replayedNote.idempotentReplay());
        assertEquals(registeredNote.noteId(), replayedNote.noteId());
        assertEquals(1, noteStore.findAll(50).size());
        assertEquals(auditCountAfterFirstWrite, roadmapService.getAuditTrail(50).size());
    }
}
