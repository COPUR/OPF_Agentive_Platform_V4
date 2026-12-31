package com.xbank.opf.party.infrastructure.bdd;

import static org.assertj.core.api.Assertions.assertThat;

import com.xbank.opf.party.application.service.OzoneServiceLevelMonitorService;
import com.xbank.opf.party.domain.model.OzoneSampleIngestionReceipt;
import com.xbank.opf.party.domain.model.OzoneServiceLevelPolicy;
import com.xbank.opf.party.domain.model.OzoneSloAlert;
import com.xbank.opf.party.domain.model.OzoneSloEvaluationReport;
import com.xbank.opf.party.domain.model.OzoneSloException;
import com.xbank.opf.party.domain.model.OzoneTrafficSample;
import com.xbank.opf.party.domain.model.OzoneTrafficSource;
import com.xbank.opf.party.domain.model.RolloutStageState;
import com.xbank.opf.party.infrastructure.adapter.in.web.OzoneServiceLevelController;
import com.xbank.opf.party.infrastructure.adapter.out.telemetry.InMemoryOzoneSloMonitoringAdapter;
import com.xbank.opf.party.infrastructure.config.security.ApiSecurityConfig;
import com.xbank.opf.party.infrastructure.config.security.MtlsCertificateBindingValidator;
import io.cucumber.java.en.Given;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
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

public class Opf75OzoneConnectSloStepDefinitions {

    private static final Instant FIXED_NOW = Instant.parse("2026-12-31T15:00:00Z");
    private static final String ISSUER = "https://idp.example.xbank.test/realms/opf-v4";
    private static final String THUMBPRINT = MtlsCertificateBindingValidator.computeX5tS256(
            "opf-75-bdd-cert".getBytes(StandardCharsets.UTF_8));

    private static final AtomicReference<OzoneServiceLevelMonitorService> ACTIVE_SERVICE = new AtomicReference<>();
    private static final AtomicReference<Jwt> ACTIVE_JWT = new AtomicReference<>();

    @Configuration
    @EnableWebMvc
    @EnableWebSecurity
    @Import(ApiSecurityConfig.class)
    static class BddSloSecurityConfig {
        @Bean
        OzoneServiceLevelController ozoneServiceLevelController() {
            return new OzoneServiceLevelController(ACTIVE_SERVICE.get());
        }

        @Bean
        JwtDecoder jwtDecoder() {
            return token -> ACTIVE_JWT.get();
        }
    }

    private InMemoryOzoneSloMonitoringAdapter adapter;
    private OzoneServiceLevelMonitorService service;
    private final List<OzoneSampleIngestionReceipt> receipts = new ArrayList<>();
    private OzoneSloEvaluationReport latestReport;
    private OzoneSloException capturedError;
    private int lastHttpStatus;

    @Given("the UAE Open Finance v2.1 Ozone Connect service-level monitor is configured with min availability {double}, max p95 {long} ms, max error rate {double}, and min data quality {double}")
    public void givenMonitorConfigured(
            double minAvailability,
            long maxP95Ms,
            double maxErrorRate,
            double minDataQuality
    ) {
        this.adapter = new InMemoryOzoneSloMonitoringAdapter();
        this.service = new OzoneServiceLevelMonitorService(
                adapter,
                new OzoneServiceLevelPolicy(minAvailability, maxP95Ms, maxErrorRate, minDataQuality),
                5000,
                200,
                true,
                Clock.fixed(FIXED_NOW, ZoneOffset.UTC)
        );
        this.receipts.clear();
        this.latestReport = null;
        this.capturedError = null;
        this.lastHttpStatus = 0;
    }

    @Given("the UAE Open Finance v2.1 Ozone Connect service-level monitor has active release {string} at rollout stage {string}")
    public void givenMonitorWithActiveRelease(String releaseId, String stageName) {
        givenMonitorConfigured(99.5, 750L, 0.5, 99.9);
        RolloutStageState target = RolloutStageState.valueOf(stageName);
        service.transitionReleaseStage("idem-stage-init-1", releaseId, RolloutStageState.STAGE_1_PCT);
        if (target == RolloutStageState.STAGE_10_PCT) {
            service.transitionReleaseStage("idem-stage-init-10", releaseId, RolloutStageState.STAGE_10_PCT);
        } else if (target == RolloutStageState.STAGE_100_PCT) {
            service.transitionReleaseStage("idem-stage-init-10", releaseId, RolloutStageState.STAGE_10_PCT);
            service.transitionReleaseStage("idem-stage-init-100", releaseId, RolloutStageState.STAGE_100_PCT);
        }
    }

    @When("{int} synthetic and {int} live Ozone Connect traffic samples complete on {string} and {string} with status {int}, latency {long} ms, and valid data quality")
    public void whenHealthySamplesRecorded(
            int syntheticCount,
            int liveCount,
            String endpointA,
            String endpointB,
            int statusCode,
            long latencyMs
    ) {
        for (int i = 0; i < syntheticCount; i++) {
            String ep = (i % 2 == 0) ? endpointA : endpointB;
            receipts.add(service.recordTrafficSample(new OzoneTrafficSample(
                    "syn-" + i, ep, OzoneTrafficSource.SYNTHETIC, statusCode, latencyMs, true, null, FIXED_NOW
            )));
        }
        for (int i = 0; i < liveCount; i++) {
            String ep = (i % 2 == 0) ? endpointA : endpointB;
            receipts.add(service.recordTrafficSample(new OzoneTrafficSample(
                    "live-" + i, ep, OzoneTrafficSource.LIVE, statusCode, latencyMs, true, null, FIXED_NOW
            )));
        }
    }

    @Then("zero storage queries were executed on the hot path while recording the {int} samples")
    public void thenZeroHotPathQueriesWhileRecording(int expectedCount) {
        assertThat(receipts).hasSize(expectedCount);
        assertThat(receipts).allMatch(r -> r.hotPathQueryCount() == 0 && !r.duplicate());
        assertThat(adapter.hotPathQueryCount()).isZero();
        assertThat(adapter.snapshotReadQueryCount()).isZero();
    }

    @When("an authorised operator evaluates the Ozone Connect service-level report")
    public void whenOperatorEvaluatesReport() {
        latestReport = service.evaluateServiceLevels(Optional.empty());
    }

    @Then("the report is overall compliant with {long} total samples, {long} synthetic samples, {long} live samples, availability {double}, p95 {long} ms, error rate {double}, data quality {double}, and {int} alerts")
    public void thenReportIsCompliant(
            long totalSamples,
            long syntheticSamples,
            long liveSamples,
            double availability,
            long p95Ms,
            double errorRate,
            double dataQuality,
            int alertCount
    ) {
        assertThat(latestReport).isNotNull();
        assertThat(latestReport.overallCompliant()).isTrue();
        assertThat(latestReport.totalSamples()).isEqualTo(totalSamples);
        assertThat(latestReport.syntheticSamples()).isEqualTo(syntheticSamples);
        assertThat(latestReport.liveSamples()).isEqualTo(liveSamples);
        assertThat(latestReport.overallAvailabilityPct()).isEqualTo(availability);
        assertThat(latestReport.overallP95ResponseTimeMs()).isEqualTo(p95Ms);
        assertThat(latestReport.overallErrorRatePct()).isEqualTo(errorRate);
        assertThat(latestReport.overallDataQualityPct()).isEqualTo(dataQuality);
        assertThat(latestReport.alertsRaised()).hasSize(alertCount);
    }

    @When("{int} synthetic and {int} live traffic samples on {string} record {int} HTTP 503 failures, p95 latency {long} ms, and {int} data-quality schema failures")
    public void whenBreachingSamplesRecorded(
            int syntheticCount,
            int liveCount,
            String endpoint,
            int serverErrorCount,
            long highLatencyMs,
            int dqFailureCount
    ) {
        int total = syntheticCount + liveCount;
        for (int i = 0; i < total; i++) {
            OzoneTrafficSource source = i < syntheticCount ? OzoneTrafficSource.SYNTHETIC : OzoneTrafficSource.LIVE;
            int status = i < serverErrorCount ? 503 : 200;
            long latency = (i < 5) ? highLatencyMs : 150L;
            boolean dqValid = i >= dqFailureCount;
            receipts.add(service.recordTrafficSample(new OzoneTrafficSample(
                    "breach-" + i, endpoint, source, status, latency, dqValid, "rel-2026-12-rc1", FIXED_NOW
            )));
        }
    }

    @When("an authorised operator evaluates the Ozone Connect service-level report with idempotency key {string}")
    public void whenOperatorEvaluatesReportWithKey(String idempotencyKey) {
        latestReport = service.evaluateServiceLevels(Optional.of(idempotencyKey));
    }

    @Then("the report is non-compliant with breached metrics {string}")
    public void thenReportIsNonCompliant(String csvMetrics) {
        assertThat(latestReport).isNotNull();
        assertThat(latestReport.overallCompliant()).isFalse();
        List<String> expected = Arrays.asList(csvMetrics.split(","));
        assertThat(latestReport.endpointSummaries()).hasSize(1);
        assertThat(latestReport.endpointSummaries().get(0).breachedMetrics()).containsAll(expected);
    }

    @Then("{int} CRITICAL alert is raised with automatic rollback triggered from {string} to {string} and release feature flag disabled")
    public void thenCriticalAlertAndAutoRollback(int expectedAlertCount, String fromStage, String toStage) {
        assertThat(latestReport.alertsRaised()).hasSize(expectedAlertCount);
        OzoneSloAlert alert = latestReport.alertsRaised().get(0);
        assertThat(alert.severity()).isEqualTo("CRITICAL");
        assertThat(alert.automaticRollbackTriggered()).isTrue();
        assertThat(alert.previousRolloutStage()).isEqualTo(RolloutStageState.valueOf(fromStage));
        assertThat(alert.currentRolloutStage()).isEqualTo(RolloutStageState.valueOf(toStage));
        assertThat(alert.featureFlagEnabled()).isFalse();
        assertThat(latestReport.rolloutState().stage()).isEqualTo(RolloutStageState.valueOf(toStage));
        assertThat(latestReport.rolloutState().featureFlagEnabled()).isFalse();
    }

    @When("an invalid traffic sample with blank endpoint or negative latency is submitted")
    public void whenInvalidTrafficSampleSubmitted() {
        try {
            service.recordTrafficSample(new OzoneTrafficSample(
                    "bad-smp-1", "   ", OzoneTrafficSource.LIVE, 200, -5L, true, null, FIXED_NOW
            ));
        } catch (OzoneSloException ex) {
            this.capturedError = ex;
        }
    }

    @Then("sample ingestion fails closed with error code {string} and zero partial samples are stored")
    public void thenSampleIngestionFailsClosed(String expectedErrorCode) {
        assertThat(capturedError).isNotNull();
        assertThat(capturedError.errorCode()).isEqualTo(expectedErrorCode);
        assertThat(capturedError.httpStatus()).isEqualTo(400);
        assertThat(adapter.readSamplesSnapshot()).isEmpty();
    }

    @When("a caller with identity type {string} and scope {string} requests the Ozone Connect service-level report")
    public void whenCallerRequestsSloReportOverHttp(String identityType, String scope) throws Exception {
        ACTIVE_SERVICE.set(service);
        ACTIVE_JWT.set(Jwt.withTokenValue("slo-test-token")
                .header("alg", "RS256")
                .claim("iss", ISSUER)
                .claim("sub", "caller-" + identityType.toLowerCase())
                .claim("aud", List.of("opf-internal-api", "opf-developer-api"))
                .claim("identity_type", identityType)
                .claim("scope", scope)
                .claim("azp", "client-" + identityType.toLowerCase())
                .claim("cnf", Map.of("x5t#S256", THUMBPRINT))
                .issuedAt(Instant.now())
                .expiresAt(Instant.now().plusSeconds(300))
                .build());

        try (AnnotationConfigWebApplicationContext ctx = new AnnotationConfigWebApplicationContext()) {
            ctx.setServletContext(new MockServletContext());
            ctx.register(BddSloSecurityConfig.class);
            ctx.refresh();

            FilterChainProxy springSecurityFilterChain = ctx.getBean("springSecurityFilterChain", FilterChainProxy.class);
            MockMvc mockMvc = MockMvcBuilders.webAppContextSetup(ctx)
                    .addFilters(springSecurityFilterChain)
                    .build();

            MvcResult res = mockMvc.perform(MockMvcRequestBuilders.get("/portal/ozone-slo/report")
                            .header("Authorization", "Bearer slo-test-token")
                            .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, THUMBPRINT))
                    .andReturn();
            this.lastHttpStatus = res.getResponse().getStatus();
        }
    }

    @Then("the service-level report request is refused with HTTP status {int}")
    public void thenSloReportRefused(int expectedStatus) {
        assertThat(lastHttpStatus).isEqualTo(expectedStatus);
    }

    @When("traffic sample {string} on {string} with HTTP {int} and latency {long} ms is submitted twice")
    public void whenSampleSubmittedTwice(String sampleId, String endpoint, int statusCode, long latencyMs) {
        OzoneTrafficSample sample = new OzoneTrafficSample(
                sampleId, endpoint, OzoneTrafficSource.SYNTHETIC, statusCode, latencyMs, true, "rel-2026-12-idem", FIXED_NOW
        );
        receipts.add(service.recordTrafficSample(sample));
        receipts.add(service.recordTrafficSample(sample));
    }

    @When("an authorised operator evaluates the Ozone Connect service-level report twice with idempotency key {string}")
    public void whenOperatorEvaluatesReportTwice(String idempotencyKey) {
        service.evaluateServiceLevels(Optional.of(idempotencyKey));
        latestReport = service.evaluateServiceLevels(Optional.of(idempotencyKey));
    }

    @Then("the second sample submission is flagged as a duplicate and total recorded samples remain {long} with exactly {int} alert and rollout stage {string}")
    public void thenIdempotentSampleAndAlertVerified(long expectedSamples, int expectedAlerts, String expectedStage) {
        assertThat(receipts).hasSize(2);
        assertThat(receipts.get(0).duplicate()).isFalse();
        assertThat(receipts.get(1).duplicate()).isTrue();
        assertThat(latestReport.totalSamples()).isEqualTo(expectedSamples);
        assertThat(latestReport.alertsRaised()).hasSize(expectedAlerts);
        assertThat(latestReport.rolloutState().stage()).isEqualTo(RolloutStageState.valueOf(expectedStage));
    }
}
