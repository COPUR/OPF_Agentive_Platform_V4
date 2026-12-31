package com.xbank.opf.party.infrastructure.bdd;

import static org.assertj.core.api.Assertions.assertThat;

import com.xbank.opf.party.application.service.AmlFraudMonitoringService;
import com.xbank.opf.party.domain.model.AmlFraudAssessmentDecision;
import com.xbank.opf.party.domain.model.AmlFraudAuditEvent;
import com.xbank.opf.party.domain.model.AmlFraudDecisionState;
import com.xbank.opf.party.domain.model.AmlFraudMonitoringException;
import com.xbank.opf.party.domain.model.AmlFraudPolicyThresholds;
import com.xbank.opf.party.domain.model.AmlFraudResponseAction;
import com.xbank.opf.party.domain.model.PaymentRiskEvaluationCommand;
import com.xbank.opf.party.domain.model.TppRiskIndicators;
import com.xbank.opf.party.infrastructure.adapter.in.web.AmlFraudMonitoringController;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryAmlFraudMonitoringAdapter;
import com.xbank.opf.party.infrastructure.config.security.ApiSecurityConfig;
import com.xbank.opf.party.infrastructure.config.security.MtlsCertificateBindingValidator;
import io.cucumber.java.en.Given;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockServletContext;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.web.FilterChainProxy;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.support.AnnotationConfigWebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;

public class Opf73AmlFraudRiskHooksStepDefinitions {

    private static final Instant FIXED_NOW = Instant.parse("2026-12-31T18:00:00Z");
    private static final String ISSUER = "https://idp.example.xbank.test/realms/opf-v4";
    private static final String THUMBPRINT = MtlsCertificateBindingValidator.computeX5tS256(
            "opf-73-bdd-cert".getBytes(StandardCharsets.UTF_8));

    private static final AtomicReference<AmlFraudMonitoringService> ACTIVE_SERVICE = new AtomicReference<>();
    private static final AtomicReference<Jwt> ACTIVE_JWT = new AtomicReference<>();

    @Configuration
    @EnableWebMvc
    @EnableWebSecurity
    @Import(ApiSecurityConfig.class)
    static class BddAmlSecurityConfig {
        @Bean
        AmlFraudMonitoringController amlFraudMonitoringController() {
            return new AmlFraudMonitoringController(ACTIVE_SERVICE.get());
        }

        @Bean
        JwtDecoder jwtDecoder() {
            return token -> ACTIVE_JWT.get();
        }
    }

    private InMemoryAmlFraudMonitoringAdapter adapter;
    private AmlFraudMonitoringService service;
    private AmlFraudAssessmentDecision firstDecision;
    private AmlFraudAssessmentDecision latestDecision;
    private AmlFraudMonitoringException capturedError;
    private int lastHttpStatus;

    @Given("the UAE Open Finance v2.1 real-time AML and fraud monitoring engine is active with step-up threshold {int} and review threshold {int}")
    public void givenAmlEngineActive(int stepUpThreshold, int reviewThreshold) {
        this.adapter = new InMemoryAmlFraudMonitoringAdapter();
        this.service = new AmlFraudMonitoringService(
                adapter,
                new AmlFraudPolicyThresholds(stepUpThreshold, reviewThreshold, new BigDecimal("10000.00"), 1),
                5000,
                10000,
                true,
                Clock.fixed(FIXED_NOW, ZoneOffset.UTC)
        );
        this.firstDecision = null;
        this.latestDecision = null;
        this.capturedError = null;
        this.lastHttpStatus = 0;
    }

    @When("TPP {string} initiates payment {string} of {string} {string} to {string} with idempotency key {string} and low-risk indicators \\(score {int}, country {string}, channel {string}\\)")
    public void whenLowRiskPaymentInitiated(
            String tppId,
            String paymentId,
            String amount,
            String currency,
            String creditorAccount,
            String idempotencyKey,
            int riskScore,
            String country,
            String channel
    ) {
        TppRiskIndicators indicators = new TppRiskIndicators(
                "dev-fp-clean-01",
                "198.51.100.14",
                country,
                channel,
                riskScore,
                false,
                false,
                false,
                false,
                false,
                420
        );
        latestDecision = service.evaluatePaymentRisk(new PaymentRiskEvaluationCommand(
                paymentId,
                "cns-73-001",
                idempotencyKey,
                tppId,
                creditorAccount,
                new BigDecimal(amount),
                currency,
                indicators,
                "corr-73-low-1"
        ));
    }

    @Then("the AML and fraud decision is {string} with settlement permitted, step-up not required, manual review not required, and hot-path I\\/O operations at most {int}")
    public void thenDecisionIsAllowWithinIoBudget(String expectedState, int maxIoOps) {
        assertThat(latestDecision).isNotNull();
        assertThat(latestDecision.state()).isEqualTo(AmlFraudDecisionState.valueOf(expectedState));
        assertThat(latestDecision.settlementPermitted()).isTrue();
        assertThat(latestDecision.stepUpRequired()).isFalse();
        assertThat(latestDecision.manualReviewRequired()).isFalse();
        assertThat(latestDecision.hotPathIoOps()).isLessThanOrEqualTo(maxIoOps);
    }

    @Then("the recorded risk indicators and SHA-256 hash-chained audit event exist for payment {string} with verified chain integrity")
    public void thenRecordedIndicatorsAndAuditVerified(String paymentId) {
        assertThat(latestDecision.paymentId()).isEqualTo(paymentId);
        assertThat(latestDecision.recordedIndicators().geoLocationCountry()).isEqualTo("AE");
        List<AmlFraudAuditEvent> trail = service.getAuditTrail(latestDecision.assessmentId());
        assertThat(trail).hasSize(1);
        assertThat(trail.get(0).entryHash()).hasSize(64);
        assertThat(service.verifyAuditChainIntegrity()).isTrue();
    }

    @When("TPP {string} initiates payment {string} of {string} {string} to {string} with idempotency key {string} carrying velocity anomaly and new beneficiary indicators")
    public void whenStepUpRiskPaymentInitiated(
            String tppId,
            String paymentId,
            String amount,
            String currency,
            String creditorAccount,
            String idempotencyKey
    ) {
        TppRiskIndicators indicators = new TppRiskIndicators(
                "dev-fp-vel-02",
                "198.51.100.22",
                "AE",
                "WEB",
                45,
                true,
                true,
                false,
                false,
                false,
                30
        );
        latestDecision = service.evaluatePaymentRisk(new PaymentRiskEvaluationCommand(
                paymentId,
                "cns-73-002",
                idempotencyKey,
                tppId,
                creditorAccount,
                new BigDecimal(amount),
                currency,
                indicators,
                "corr-73-stepup-1"
        ));
    }

    @Then("the AML and fraud decision is {string} with settlement not permitted and step-up authentication required")
    public void thenDecisionHeldForStepUp(String expectedState) {
        assertThat(latestDecision.state()).isEqualTo(AmlFraudDecisionState.valueOf(expectedState));
        assertThat(latestDecision.settlementPermitted()).isFalse();
        assertThat(latestDecision.stepUpRequired()).isTrue();
        assertThat(latestDecision.triggeredIndicators()).contains("VELOCITY_ANOMALY", "NEW_BENEFICIARY_HIGH_AMOUNT");
    }

    @Then("an authorised compliance operator completing step-up verification transitions assessment for {string} to {string} with settlement permitted and {int} chained audit events")
    public void thenStepUpCompletionClearsAssessment(String paymentId, String expectedState, int expectedAuditCount) {
        AmlFraudAssessmentDecision cleared = service.respondToHeldAssessment(
                latestDecision.assessmentId(),
                "idem-stepup-verify-1",
                AmlFraudResponseAction.COMPLETE_STEP_UP,
                "ops-analyst-1",
                "SCA_BIOMETRIC_CHALLENGE_PASSED"
        );
        assertThat(cleared.paymentId()).isEqualTo(paymentId);
        assertThat(cleared.state()).isEqualTo(AmlFraudDecisionState.valueOf(expectedState));
        assertThat(cleared.settlementPermitted()).isTrue();
        assertThat(service.getAuditTrail(cleared.assessmentId())).hasSize(expectedAuditCount);
        assertThat(service.verifyAuditChainIntegrity()).isTrue();
    }

    @When("TPP {string} initiates payment {string} of {string} {string} to {string} with idempotency key {string} carrying a sanctions watchlist hit")
    public void whenSanctionsHitPaymentInitiated(
            String tppId,
            String paymentId,
            String amount,
            String currency,
            String creditorAccount,
            String idempotencyKey
    ) {
        TppRiskIndicators indicators = new TppRiskIndicators(
                "dev-fp-sanction-03",
                "203.0.113.55",
                "AE",
                "API_AGENT",
                30,
                false,
                false,
                false,
                false,
                true,
                15
        );
        latestDecision = service.evaluatePaymentRisk(new PaymentRiskEvaluationCommand(
                paymentId,
                "cns-73-003",
                idempotencyKey,
                tppId,
                creditorAccount,
                new BigDecimal(amount),
                currency,
                indicators,
                "corr-73-crit-1"
        ));
    }

    @Then("the AML and fraud decision is {string} with settlement not permitted and manual compliance review required")
    public void thenDecisionHeldForComplianceReview(String expectedState) {
        assertThat(latestDecision.state()).isEqualTo(AmlFraudDecisionState.valueOf(expectedState));
        assertThat(latestDecision.settlementPermitted()).isFalse();
        assertThat(latestDecision.manualReviewRequired()).isTrue();
        assertThat(latestDecision.triggeredIndicators()).contains("SANCTIONS_WATCHLIST_HIT");
    }

    @When("a caller with identity type {string} and scope {string} attempts to respond to the held AML assessment")
    public void whenUnauthorizedRoleRespondsOverHttp(String identityType, String scope) throws Exception {
        ACTIVE_SERVICE.set(service);
        ACTIVE_JWT.set(Jwt.withTokenValue("aml-test-token")
                .header("alg", "RS256")
                .claim("iss", ISSUER)
                .claim("sub", "caller-" + identityType.toLowerCase())
                .claim("aud", List.of("opf-internal-api", "opf-open-finance-api"))
                .claim("identity_type", identityType)
                .claim("scope", scope)
                .claim("azp", "client-" + identityType.toLowerCase())
                .claim("cnf", Map.of("x5t#S256", THUMBPRINT))
                .issuedAt(Instant.now())
                .expiresAt(Instant.now().plusSeconds(300))
                .build());

        try (AnnotationConfigWebApplicationContext ctx = new AnnotationConfigWebApplicationContext()) {
            ctx.setServletContext(new MockServletContext());
            ctx.register(BddAmlSecurityConfig.class);
            ctx.refresh();

            FilterChainProxy chain = ctx.getBean("springSecurityFilterChain", FilterChainProxy.class);
            MockMvc mockMvc = MockMvcBuilders.webAppContextSetup(ctx).addFilters(chain).build();

            MvcResult res = mockMvc.perform(MockMvcRequestBuilders.post(
                                    "/internal/sca/aml-fraud/assessments/" + latestDecision.assessmentId() + "/respond")
                            .header("Authorization", "Bearer aml-test-token")
                            .header("Idempotency-Key", "idem-unauth-1")
                            .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, THUMBPRINT)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {
                                      "action": "APPROVE_REVIEW",
                                      "reason": "UNAUTHORIZED_ATTEMPT"
                                    }
                                    """))
                    .andReturn();
            this.lastHttpStatus = res.getResponse().getStatus();
        }
    }

    @Then("the compliance response request is refused with HTTP status {int}")
    public void thenComplianceResponseRefused(int expectedStatus) {
        assertThat(lastHttpStatus).isEqualTo(expectedStatus);
    }

    @When("an authorised compliance operator blocks the held assessment for {string} with reason {string}")
    public void whenOperatorBlocksAssessment(String paymentId, String reason) {
        latestDecision = service.respondToHeldAssessment(
                latestDecision.assessmentId(),
                "idem-block-sanctions-1",
                AmlFraudResponseAction.BLOCK_PAYMENT,
                "compliance-officer-1",
                reason
        );
        assertThat(latestDecision.paymentId()).isEqualTo(paymentId);
    }

    @Then("the assessment transitions to {string} with settlement not permitted and verified hash-chained audit trail")
    public void thenAssessmentBlockedWithAudit(String expectedState) {
        assertThat(latestDecision.state()).isEqualTo(AmlFraudDecisionState.valueOf(expectedState));
        assertThat(latestDecision.settlementPermitted()).isFalse();
        assertThat(service.getAuditTrail(latestDecision.assessmentId())).hasSize(2);
        assertThat(service.verifyAuditChainIntegrity()).isTrue();
    }

    @When("TPP {string} submits a payment risk evaluation with invalid risk score {int} and blank payment identifier")
    public void whenInvalidRiskEvaluationSubmitted(String tppId, int invalidScore) {
        try {
            TppRiskIndicators badIndicators = new TppRiskIndicators(
                    "dev-bad", "198.51.100.1", "AE", "WEB", invalidScore,
                    false, false, false, false, false, 10
            );
            service.evaluatePaymentRisk(new PaymentRiskEvaluationCommand(
                    "   ", "cns-bad", "idem-bad", tppId, "AE070331234567890123456",
                    new BigDecimal("100.00"), "AED", badIndicators, "corr-bad"
            ));
        } catch (AmlFraudMonitoringException ex) {
            this.capturedError = ex;
        }
    }

    @Then("AML and fraud evaluation fails closed with error code {string} and zero assessments are persisted")
    public void thenEvaluationFailsClosedWithZeroState(String expectedErrorCode) {
        assertThat(capturedError).isNotNull();
        assertThat(capturedError.errorCode()).isEqualTo(expectedErrorCode);
        assertThat(capturedError.httpStatus()).isEqualTo(400);
        assertThat(adapter.assessmentCount()).isZero();
    }

    @When("TPP {string} evaluates payment {string} twice with idempotency key {string} and velocity anomaly indicator")
    public void whenPaymentEvaluatedTwiceWithSameIdempotencyKey(String tppId, String paymentId, String idempotencyKey) {
        TppRiskIndicators indicators = new TppRiskIndicators(
                "dev-idem-1", "198.51.100.77", "AE", "MOBILE_APP", 55,
                true, false, false, false, false, 100
        );
        PaymentRiskEvaluationCommand cmd = new PaymentRiskEvaluationCommand(
                paymentId, "cns-idem-1", idempotencyKey, tppId, "AE070331234567890123456",
                new BigDecimal("500.00"), "AED", indicators, "corr-idem-1"
        );
        firstDecision = service.evaluatePaymentRisk(cmd);
        latestDecision = service.evaluatePaymentRisk(cmd);
    }

    @Then("the second evaluation returns the identical held assessment ID with idempotentReplay true and exactly {int} persisted assessment")
    public void thenIdempotentReplayVerified(int expectedAssessmentCount) {
        assertThat(firstDecision.idempotentReplay()).isFalse();
        assertThat(latestDecision.idempotentReplay()).isTrue();
        assertThat(latestDecision.assessmentId()).isEqualTo(firstDecision.assessmentId());
        assertThat(latestDecision.state()).isEqualTo(AmlFraudDecisionState.HELD_STEP_UP_AUTH);
        assertThat(latestDecision.settlementPermitted()).isFalse();
        assertThat(adapter.assessmentCount()).isEqualTo(expectedAssessmentCount);
    }
}
