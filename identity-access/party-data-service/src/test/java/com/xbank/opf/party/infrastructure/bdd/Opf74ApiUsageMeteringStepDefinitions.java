package com.xbank.opf.party.infrastructure.bdd;

import static org.assertj.core.api.Assertions.assertThat;

import com.xbank.opf.party.application.service.ApiUsageMeteringService;
import com.xbank.opf.party.domain.model.ApiCallUsageEvent;
import com.xbank.opf.party.domain.model.ApiUsageMeteringException;
import com.xbank.opf.party.domain.model.MeteringCallOutcome;
import com.xbank.opf.party.domain.model.MeteringIngestionReceipt;
import com.xbank.opf.party.domain.model.MeteringRecordState;
import com.xbank.opf.party.domain.model.PricingSchedule;
import com.xbank.opf.party.domain.model.TppBillingSummary;
import com.xbank.opf.party.domain.model.TppUsageBillingReport;
import com.xbank.opf.party.infrastructure.adapter.in.web.ApiUsageMeteringController;
import com.xbank.opf.party.infrastructure.adapter.out.telemetry.InMemoryAsyncApiUsageMeteringAdapter;
import com.xbank.opf.party.infrastructure.config.security.ApiSecurityConfig;
import com.xbank.opf.party.infrastructure.config.security.MtlsCertificateBindingValidator;
import io.cucumber.datatable.DataTable;
import io.cucumber.java.en.Given;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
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

public class Opf74ApiUsageMeteringStepDefinitions {

    private static final Instant FIXED_NOW = Instant.parse("2026-12-31T12:00:00Z");
    private static final String ISSUER = "https://idp.example.xbank.test/realms/opf-v4";
    private static final String THUMBPRINT = MtlsCertificateBindingValidator.computeX5tS256(
            "opf-74-bdd-cert".getBytes(StandardCharsets.UTF_8));

    private static final AtomicReference<ApiUsageMeteringService> ACTIVE_SERVICE = new AtomicReference<>();
    private static final AtomicReference<Jwt> ACTIVE_JWT = new AtomicReference<>();

    @Configuration
    @EnableWebMvc
    @EnableWebSecurity
    @Import(ApiSecurityConfig.class)
    static class BddSecurityContextConfig {
        @Bean
        ApiUsageMeteringController apiUsageMeteringController() {
            return new ApiUsageMeteringController(ACTIVE_SERVICE.get());
        }

        @Bean
        JwtDecoder jwtDecoder() {
            return token -> ACTIVE_JWT.get();
        }
    }

    private InMemoryAsyncApiUsageMeteringAdapter meteringAdapter;
    private ApiUsageMeteringService meteringService;
    private String activeBillingPeriod;
    private final List<MeteringIngestionReceipt> receipts = new ArrayList<>();
    private TppUsageBillingReport latestReport;
    private ApiUsageMeteringException capturedError;
    private int lastHttpStatus;

    @Given("the UAE Open Finance v2.1 API usage metering engine is configured for billing period {string}")
    public void givenMeteringEngineConfigured(String billingPeriod) {
        this.activeBillingPeriod = billingPeriod;
        this.meteringAdapter = new InMemoryAsyncApiUsageMeteringAdapter();
        this.meteringService = new ApiUsageMeteringService(
                meteringAdapter,
                PricingSchedule.defaultUaeOpenFinanceV21(),
                1000,
                200,
                true,
                false,
                Clock.fixed(FIXED_NOW, ZoneOffset.UTC)
        );
        this.receipts.clear();
        this.latestReport = null;
        this.capturedError = null;
        this.lastHttpStatus = 0;
    }

    @When("the following completed TPP API calls are emitted from the gateway hot path:")
    public void whenCompletedCallsEmittedFromHotPath(DataTable dataTable) {
        for (Map<String, String> row : dataTable.asMaps(String.class, String.class)) {
            ApiCallUsageEvent event = new ApiCallUsageEvent(
                    row.get("eventId"),
                    row.get("tppId"),
                    row.get("endpoint"),
                    activeBillingPeriod,
                    MeteringCallOutcome.valueOf(row.get("outcome")),
                    Integer.parseInt(row.get("statusCode")),
                    Long.parseLong(row.get("latencyMs")),
                    FIXED_NOW
            );
            receipts.add(meteringService.recordCompletedCall(event));
        }
    }

    @Then("zero storage queries were executed on the gateway hot path while queueing the {int} events")
    public void thenZeroHotPathQueriesExecuted(int expectedQueuedCount) {
        assertThat(receipts).hasSize(expectedQueuedCount);
        assertThat(receipts).allMatch(r -> r.hotPathQueryCount() == 0 && r.state() == MeteringRecordState.QUEUED);
        assertThat(meteringAdapter.hotPathQueryCount()).isZero();
        assertThat(meteringAdapter.reportReadQueryCount()).isZero();
        assertThat(meteringAdapter.pendingQueueDepth()).isEqualTo(expectedQueuedCount);
    }

    @When("an authorised operator requests the TPP usage and fee report for billing period {string}")
    public void whenAuthorisedOperatorRequestsReport(String billingPeriod) {
        latestReport = meteringService.generateBillingReport(billingPeriod, Optional.empty());
    }

    @Then("the report is BOOKED in currency {string} with {long} total calls, {long} billable calls, and total fees of {string}")
    public void thenReportMatchesTotals(
            String expectedCurrency,
            long expectedTotalCalls,
            long expectedBillableCalls,
            String expectedTotalFees
    ) {
        assertThat(latestReport).isNotNull();
        assertThat(latestReport.reportState()).isEqualTo(MeteringRecordState.BOOKED);
        assertThat(latestReport.currency()).isEqualTo(expectedCurrency);
        assertThat(latestReport.totalCallsAcrossTpps()).isEqualTo(expectedTotalCalls);
        assertThat(latestReport.totalBillableCallsAcrossTpps()).isEqualTo(expectedBillableCalls);
        assertThat(latestReport.totalFeesAed()).isEqualByComparingTo(new BigDecimal(expectedTotalFees));
        assertThat(meteringAdapter.pendingQueueDepth()).isZero();
        assertThat(meteringAdapter.reportReadQueryCount()).isEqualTo(1L);
    }

    @Then("TPP {string} shows {long} total calls, {long} billable calls, hub access fee {string}, variable usage fee {string}, and total fee {string}")
    public void thenTppSummaryMatches(
            String tppId,
            long totalCalls,
            long billableCalls,
            String hubFee,
            String variableFee,
            String totalFee
    ) {
        TppBillingSummary summary = latestReport.tppSummaries().stream()
                .filter(s -> s.tppId().equals(tppId))
                .findFirst()
                .orElseThrow();
        assertThat(summary.totalCalls()).isEqualTo(totalCalls);
        assertThat(summary.billableCalls()).isEqualTo(billableCalls);
        assertThat(summary.hubAccessFeeAed()).isEqualByComparingTo(new BigDecimal(hubFee));
        assertThat(summary.variableUsageFeeAed()).isEqualByComparingTo(new BigDecimal(variableFee));
        assertThat(summary.totalFeeAed()).isEqualByComparingTo(new BigDecimal(totalFee));
    }

    @Given("the UAE Open Finance v2.1 API usage metering engine has aggregated usage for billing period {string}")
    public void givenAggregatedUsageForPeriod(String billingPeriod) {
        givenMeteringEngineConfigured(billingPeriod);
        meteringService.recordCompletedCall(new ApiCallUsageEvent(
                "evt-rbac-1",
                "tpp-rbac-1",
                "GET /open-banking/v3.1/aisp/accounts",
                billingPeriod,
                MeteringCallOutcome.SUCCESS,
                200,
                12L,
                FIXED_NOW
        ));
        meteringService.flushAsyncAggregation();
    }

    @When("a caller with identity type {string} and scope {string} requests the billing report for {string}")
    public void whenCallerRequestsBillingReportOverHttp(String identityType, String scope, String billingPeriod) throws Exception {
        ACTIVE_SERVICE.set(meteringService);
        ACTIVE_JWT.set(Jwt.withTokenValue("test-token")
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
            ctx.register(BddSecurityContextConfig.class);
            ctx.refresh();

            FilterChainProxy springSecurityFilterChain = ctx.getBean("springSecurityFilterChain", FilterChainProxy.class);
            MockMvc mockMvc = MockMvcBuilders.webAppContextSetup(ctx)
                    .addFilters(springSecurityFilterChain)
                    .build();

            MvcResult res = mockMvc.perform(MockMvcRequestBuilders.get("/portal/metering/reports")
                            .param("billingPeriod", billingPeriod)
                            .header("Authorization", "Bearer test-token")
                            .header(MtlsCertificateBindingValidator.CLIENT_CERT_THUMBPRINT_HEADER, THUMBPRINT))
                    .andReturn();
            this.lastHttpStatus = res.getResponse().getStatus();
        }
    }

    @Then("the report request is refused with HTTP status {int}")
    public void thenReportRequestRefusedWithStatus(int expectedStatus) {
        assertThat(lastHttpStatus).isEqualTo(expectedStatus);
    }

    @When("an invalid completed API call with blank TPP identifier or malformed billing period {string} is submitted")
    public void whenInvalidCompletedCallSubmitted(String invalidPeriod) {
        try {
            meteringService.recordCompletedCall(new ApiCallUsageEvent(
                    "evt-invalid-1",
                    "   ",
                    "GET /open-banking/v3.1/aisp/accounts",
                    invalidPeriod,
                    MeteringCallOutcome.SUCCESS,
                    200,
                    10L,
                    FIXED_NOW
            ));
        } catch (ApiUsageMeteringException ex) {
            this.capturedError = ex;
        }
    }

    @Then("metering ingestion fails closed with error code {string} and zero partial usage state is written")
    public void thenMeteringFailsClosedWithZeroState(String expectedErrorCode) {
        assertThat(capturedError).isNotNull();
        assertThat(capturedError.errorCode()).isEqualTo(expectedErrorCode);
        assertThat(capturedError.httpStatus()).isEqualTo(400);
        assertThat(meteringAdapter.pendingQueueDepth()).isZero();
        TppUsageBillingReport emptyReport = meteringService.generateBillingReport(activeBillingPeriod, Optional.empty());
        assertThat(emptyReport.tppSummaries()).isEmpty();
        assertThat(emptyReport.totalCallsAcrossTpps()).isZero();
    }

    @When("completed API call {string} for TPP {string} on {string} is emitted twice")
    public void whenCompletedCallEmittedTwice(String eventId, String tppId, String endpoint) {
        ApiCallUsageEvent event = new ApiCallUsageEvent(
                eventId,
                tppId,
                endpoint,
                activeBillingPeriod,
                MeteringCallOutcome.SUCCESS,
                201,
                16L,
                FIXED_NOW
        );
        receipts.add(meteringService.recordCompletedCall(event));
        receipts.add(meteringService.recordCompletedCall(event));
        latestReport = meteringService.generateBillingReport(activeBillingPeriod, Optional.of(tppId));
    }

    @Then("the second emission is flagged as a duplicate with zero hot-path queries and TPP {string} is billed once at {string} AED")
    public void thenSecondEmissionIsDuplicateAndBilledOnce(String tppId, String expectedTotalFeeAed) {
        assertThat(receipts).hasSize(2);
        assertThat(receipts.get(0).duplicate()).isFalse();
        assertThat(receipts.get(1).duplicate()).isTrue();
        assertThat(receipts.get(1).hotPathQueryCount()).isZero();
        assertThat(latestReport.tppSummaries()).hasSize(1);
        TppBillingSummary summary = latestReport.tppSummaries().get(0);
        assertThat(summary.tppId()).isEqualTo(tppId);
        assertThat(summary.totalCalls()).isEqualTo(1L);
        assertThat(summary.billableCalls()).isEqualTo(1L);
        assertThat(summary.totalFeeAed()).isEqualByComparingTo(new BigDecimal(expectedTotalFeeAed));
    }
}
