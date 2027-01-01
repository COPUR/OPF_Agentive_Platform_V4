package com.xbank.opf.party.infrastructure.bdd;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.xbank.opf.party.application.service.OzoneConnectNetworkPolicyService;
import com.xbank.opf.party.domain.model.OzoneConnectAccessContext;
import com.xbank.opf.party.domain.model.OzoneConnectAccessDecision;
import com.xbank.opf.party.domain.model.OzoneConnectAccessDeniedException;
import com.xbank.opf.party.domain.model.OzoneConnectAllowlistAuditRecord;
import com.xbank.opf.party.domain.model.OzoneConnectAllowlistPolicy;
import com.xbank.opf.party.domain.model.OzoneConnectEnvironment;
import com.xbank.opf.party.domain.model.OzoneConnectSecurityValidationReport;
import com.xbank.opf.party.domain.model.OzoneConnectSecurityValidationRequest;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryOzoneConnectAllowlistAuditAdapter;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryOzoneConnectSecurityValidationStoreAdapter;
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
 * Executable BDD step definitions backing {@code features/backlog/opf_141.feature} (OPF-141).
 */
public class Opf141OzoneConnectAllowlistStepDefinitions {

    private static final Instant FIXED_NOW = Instant.parse("2026-12-31T21:00:00Z");
    private static final String C4_SUBJECT = "CN=c4.apihub.nebras-open-finance.ae,O=Nebras Open Finance,C=AE";
    private static final String TF_TPP_SUBJECT = "CN=tpp.participant.trustframework.ae,O=Regulated TPP,C=AE";

    @Configuration
    @EnableConfigurationProperties(PartyModuleProperties.class)
    static class PropertiesTestConfig {
    }

    private InMemoryOzoneConnectAllowlistAuditAdapter auditAdapter;
    private InMemoryOzoneConnectSecurityValidationStoreAdapter reportStore;
    private OzoneConnectNetworkPolicyService policyService;
    private OzoneConnectAccessDecision lastDecision;
    private OzoneConnectAccessDeniedException lastDeniedException;
    private OzoneConnectAccessContext pendingContext;
    private OzoneConnectSecurityValidationReport firstValidationReport;
    private OzoneConnectSecurityValidationReport replayedValidationReport;
    private int auditCountAfterFirstRun;
    private Throwable startupValidationFailure;

    private void initPreProdService(boolean requireEdgeGatewayIsolation) {
        auditAdapter = new InMemoryOzoneConnectAllowlistAuditAdapter();
        reportStore = new InMemoryOzoneConnectSecurityValidationStoreAdapter();
        OzoneConnectAllowlistPolicy policy = new OzoneConnectAllowlistPolicy(
                true,
                OzoneConnectEnvironment.PRE_PRODUCTION,
                Set.of(OzoneConnectAllowlistPolicy.NEBRAS_PRE_PRODUCTION_EGRESS_IP),
                Set.of(),
                requireEdgeGatewayIsolation,
                Set.of("spiffe://cluster.local/ns/opf-sandbox/sa/kong-gateway"),
                true,
                Set.of(C4_SUBJECT),
                Set.of("nebras-api-hub-c4"),
                Set.of("/open-banking/", "/souq/", "/ozone-connect/"),
                50
        );
        policyService = new OzoneConnectNetworkPolicyService(
                policy,
                auditAdapter,
                reportStore,
                Clock.fixed(FIXED_NOW, ZoneOffset.UTC)
        );
        lastDecision = null;
        lastDeniedException = null;
        pendingContext = null;
    }

    private void initProdService() {
        auditAdapter = new InMemoryOzoneConnectAllowlistAuditAdapter();
        reportStore = new InMemoryOzoneConnectSecurityValidationStoreAdapter();
        OzoneConnectAllowlistPolicy policy = new OzoneConnectAllowlistPolicy(
                true,
                OzoneConnectEnvironment.PRODUCTION,
                Set.of(OzoneConnectAllowlistPolicy.NEBRAS_PRODUCTION_EGRESS_IP),
                Set.of("198.51.100.250"),
                true,
                Set.of("spiffe://cluster.local/ns/opf-sandbox/sa/kong-gateway"),
                true,
                Set.of(C4_SUBJECT),
                Set.of("nebras-api-hub-c4"),
                Set.of("/open-banking/", "/souq/", "/ozone-connect/"),
                50
        );
        policyService = new OzoneConnectNetworkPolicyService(
                policy,
                auditAdapter,
                reportStore,
                Clock.fixed(FIXED_NOW, ZoneOffset.UTC)
        );
        firstValidationReport = null;
        replayedValidationReport = null;
    }

    @Given("the OPF Ozone Connect edge policy in pre-production with origin isolation enabled")
    public void givenOzoneConnectEdgePreProdWithOriginIsolation() {
        initPreProdService(true);
    }

    @When("an AISP accounts request arrives from allowlisted API Hub IP {string} via verified Kong SPIFFE edge with C4 certificate")
    public void whenAispRequestArrivesFromAllowlistedApiHubIp(String sourceIp) {
        lastDecision = policyService.evaluateAccess(new OzoneConnectAccessContext(
                sourceIp,
                null,
                null,
                "GET",
                "/open-banking/v3.1/aisp/accounts",
                true,
                C4_SUBJECT,
                "nebras-api-hub-c4",
                true,
                "spiffe://cluster.local/ns/opf-sandbox/sa/kong-gateway",
                "corr-opf141-card-happy"
        ));
    }

    @Then("the Ozone Connect edge admits the request with reason {string} and a verified SHA-256 audit chain")
    public void thenOzoneConnectEdgeAdmitsRequestWithReason(String expectedReason) {
        assertNotNull(lastDecision);
        assertTrue(lastDecision.allowed());
        assertEquals(expectedReason, lastDecision.reasonCode());
        assertTrue(policyService.verifyAuditIntegrity());
        assertEquals(1, policyService.getRecentAuditTrail(10).size());
    }

    @Given("an external caller from unallowlisted IP {string} presenting a Trust Framework certificate to pre-production Ozone Connect")
    public void givenUnallowlistedExternalCallerWithTrustFrameworkCert(String sourceIp) {
        initPreProdService(true);
        pendingContext = new OzoneConnectAccessContext(
                sourceIp,
                null,
                null,
                "GET",
                "/open-banking/v3.1/aisp/accounts",
                true,
                TF_TPP_SUBJECT,
                "nebras-api-hub-c4",
                true,
                "spiffe://cluster.local/ns/opf-sandbox/sa/kong-gateway",
                "corr-opf141-card-neg"
        );
    }

    @When("the Ozone Connect edge policy evaluates the request")
    public void whenOzoneConnectEdgePolicyEvaluatesRequest() {
        try {
            policyService.evaluateAccess(pendingContext);
        } catch (OzoneConnectAccessDeniedException ex) {
            lastDeniedException = ex;
        }
    }

    @Then("the request is rejected with {string} and HTTP 403 while writing zero validation report state")
    public void thenOzoneConnectRequestRejectedWithZeroReportState(String expectedReason) {
        assertNotNull(lastDeniedException);
        assertEquals(expectedReason, lastDeniedException.reasonCode());
        assertEquals(403, lastDeniedException.httpStatus());
        assertTrue(reportStore.findAll(10).isEmpty());
        assertTrue(policyService.verifyAuditIntegrity());
        List<OzoneConnectAllowlistAuditRecord> trail = policyService.getRecentAuditTrail(10);
        assertEquals(1, trail.size());
        assertEquals(OzoneConnectAllowlistAuditRecord.Outcome.BLOCKED, trail.getFirst().outcome());
    }

    @Given("a production Ozone Connect Security Validation run already completed with idempotency key {string}")
    public void givenProductionSecurityValidationAlreadyCompleted(String idempotencyKey) {
        initProdService();
        firstValidationReport = policyService.runSecurityValidation(new OzoneConnectSecurityValidationRequest(
                idempotencyKey,
                "198.51.100.44",
                "198.51.100.250",
                C4_SUBJECT,
                TF_TPP_SUBJECT,
                "corr-opf141-idem-1"
        ));
        auditCountAfterFirstRun = policyService.getRecentAuditTrail(50).size();
    }

    @When("the identical production Security Validation run is replayed with {string}")
    public void whenIdenticalProductionSecurityValidationReplayed(String idempotencyKey) {
        replayedValidationReport = policyService.runSecurityValidation(new OzoneConnectSecurityValidationRequest(
                idempotencyKey,
                "198.51.100.44",
                "198.51.100.250",
                C4_SUBJECT,
                TF_TPP_SUBJECT,
                "corr-opf141-idem-retry"
        ));
    }

    @Then("the original Security Validation report is returned as an idempotent replay with zero duplicate reports or audit entries")
    public void thenOriginalSecurityValidationReportReturnedAsReplay() {
        assertNotNull(firstValidationReport);
        assertNotNull(replayedValidationReport);
        assertFalse(firstValidationReport.idempotentReplay());
        assertTrue(replayedValidationReport.idempotentReplay());
        assertEquals(firstValidationReport.validationRunId(), replayedValidationReport.validationRunId());
        assertEquals(1, reportStore.findAll(50).size());
        assertEquals(auditCountAfterFirstRun, policyService.getRecentAuditTrail(50).size());
    }

    @Given("the OPF Ozone Connect endpoints in pre-production")
    public void givenOzoneConnectEndpointsInPreProduction() {
        initPreProdService(false);
    }

    @When("a connection arrives from {string} with a valid API Hub C4 certificate")
    public void whenConnectionArrivesWithValidC4Cert(String sourceIp) {
        lastDecision = policyService.evaluateAccess(new OzoneConnectAccessContext(
                sourceIp,
                null,
                null,
                "POST",
                "/open-banking/v3.1/pisp/consents/c-001/payments",
                true,
                C4_SUBJECT,
                "nebras-api-hub-c4",
                true,
                "spiffe://cluster.local/ns/opf-sandbox/sa/kong-gateway",
                "corr-preprod-c4"
        ));
    }

    @Then("it is accepted with a verified SHA-256 audit entry")
    public void thenAcceptedWithVerifiedSha256Audit() {
        assertNotNull(lastDecision);
        assertTrue(lastDecision.allowed());
        assertEquals(64, lastDecision.auditHash().length());
        assertTrue(policyService.verifyAuditIntegrity());
    }

    @When("a connection arrives from {string} with a valid Trust Framework certificate")
    public void whenConnectionArrivesFromNonAllowlistedWithTfCert(String sourceIp) {
        try {
            policyService.evaluateAccess(new OzoneConnectAccessContext(
                    sourceIp,
                    null,
                    null,
                    "GET",
                    "/open-banking/v3.1/aisp/accounts",
                    true,
                    TF_TPP_SUBJECT,
                    "tpp-client-01",
                    true,
                    "spiffe://cluster.local/ns/opf-sandbox/sa/kong-gateway",
                    "corr-preprod-nonallowlisted"
            ));
        } catch (OzoneConnectAccessDeniedException ex) {
            lastDeniedException = ex;
        }
    }

    @Then("it is blocked before application processing with zero downstream state mutation")
    public void thenBlockedBeforeApplicationProcessing() {
        assertNotNull(lastDeniedException);
        assertEquals("SOURCE_IP_NOT_ALLOWLISTED", lastDeniedException.reasonCode());
        assertEquals(403, lastDeniedException.httpStatus());
        assertEquals(64, lastDeniedException.auditHash().length());
        assertTrue(policyService.verifyAuditIntegrity());
    }

    @Given("a request carrying X-Forwarded-For set to {string} from non-allowlisted source {string}")
    public void givenSpoofedXForwardedForRequest(String spoofedXff, String realSourceIp) {
        initPreProdService(false);
        pendingContext = new OzoneConnectAccessContext(
                realSourceIp,
                spoofedXff,
                spoofedXff,
                "GET",
                "/open-banking/v3.1/aisp/accounts",
                true,
                C4_SUBJECT,
                "nebras-api-hub-c4",
                true,
                "spiffe://cluster.local/ns/opf-sandbox/sa/kong-gateway",
                "corr-xff-spoof"
        );
    }

    @When("it reaches the Ozone Connect edge")
    public void whenSpoofedRequestReachesEdge() {
        try {
            policyService.evaluateAccess(pendingContext);
        } catch (OzoneConnectAccessDeniedException ex) {
            lastDeniedException = ex;
        }
    }

    @Then("it is blocked based on the real source address and audited as spoofing rejected")
    public void thenBlockedOnRealSourceAddressAndAudited() {
        assertNotNull(lastDeniedException);
        assertEquals("SOURCE_IP_SPOOFING_ATTEMPT_BLOCKED", lastDeniedException.reasonCode());
        List<OzoneConnectAllowlistAuditRecord> trail = policyService.getRecentAuditTrail(10);
        assertEquals(1, trail.size());
        assertTrue(trail.getFirst().forwardedHeaderIgnored());
        assertEquals("198.51.100.88", trail.getFirst().realSourceIp());
    }

    @Given("an edge gateway enforces the Ozone Connect IP allowlist")
    public void givenEdgeGatewayEnforcesAllowlist() {
        initPreProdService(true);
    }

    @When("the origin is called directly without verified edge attestation")
    public void whenOriginCalledDirectly() {
        try {
            policyService.evaluateAccess(new OzoneConnectAccessContext(
                    "20.233.146.165",
                    null,
                    null,
                    "GET",
                    "/open-banking/v3.1/aisp/accounts",
                    true,
                    C4_SUBJECT,
                    "nebras-api-hub-c4",
                    false,
                    null,
                    "corr-direct-origin"
            ));
        } catch (OzoneConnectAccessDeniedException ex) {
            lastDeniedException = ex;
        }
    }

    @Then("it is rejected as unreachable before reaching regulated Open Finance handlers")
    public void thenDirectOriginRejectedAsUnreachable() {
        assertNotNull(lastDeniedException);
        assertEquals("DIRECT_ORIGIN_ACCESS_BLOCKED", lastDeniedException.reasonCode());
        assertEquals(403, lastDeniedException.httpStatus());
    }

    @Given("per-environment Ozone Connect IP allowlist configuration")
    public void givenPerEnvironmentAllowlistConfig() {
        startupValidationFailure = null;
    }

    @When("the configuration contains a missing or malformed egress IP entry")
    public void whenConfigurationContainsMalformedEgressIp() {
        new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(ValidationAutoConfiguration.class))
                .withUserConfiguration(PropertiesTestConfig.class)
                .withPropertyValues(
                        "opf.ozone-connect.enabled=true",
                        "opf.ozone-connect.environment=PRODUCTION",
                        "opf.ozone-connect.allowed-egress-ips[0]=0.0.0.0/0"
                )
                .run(ctx -> startupValidationFailure = ctx.getStartupFailure());
    }

    @Then("the single validated config loader refuses to start with a validation failure")
    public void thenConfigLoaderRefusesToStart() {
        assertNotNull(startupValidationFailure, "Expected startup failure on malformed/wildcard egress IP");
        Throwable root = startupValidationFailure;
        while (root.getCause() != null) {
            root = root.getCause();
        }
        assertInstanceOf(BindValidationException.class, root);
    }

    @Given("the Ozone Connect production Security Validation harness for {string}")
    public void givenProductionSecurityValidationHarness(String prodEgressIp) {
        assertEquals("20.233.220.125", prodEgressIp);
        initProdService();
    }

    @When("Security Validation tests 1 to 4 are executed with an idempotency key and replayed")
    public void whenSecurityValidationTestsExecutedAndReplayed() {
        OzoneConnectSecurityValidationRequest request = new OzoneConnectSecurityValidationRequest(
                "idem-pentest-prod-001",
                "203.0.113.55",
                "198.51.100.250",
                C4_SUBJECT,
                TF_TPP_SUBJECT,
                "corr-pentest-prod-001"
        );
        firstValidationReport = policyService.runSecurityValidation(request);
        auditCountAfterFirstRun = policyService.getRecentAuditTrail(50).size();
        replayedValidationReport = policyService.runSecurityValidation(request);
    }

    @Then("each test produces the documented rejection and re-running returns the identical report without duplicate audit state")
    public void thenPenTestSuiteAllPassAndIdempotent() {
        assertNotNull(firstValidationReport);
        assertTrue(firstValidationReport.allTestsPassed());
        assertEquals(4, firstValidationReport.results().size());
        assertTrue(firstValidationReport.results().stream().allMatch(r -> r.passed()));
        assertTrue(replayedValidationReport.idempotentReplay());
        assertEquals(firstValidationReport.validationRunId(), replayedValidationReport.validationRunId());
        assertEquals(auditCountAfterFirstRun, policyService.getRecentAuditTrail(50).size());
    }
}
