package com.xbank.opf.party.application.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.xbank.opf.party.domain.model.ApiCallUsageEvent;
import com.xbank.opf.party.domain.model.ApiUsageMeteringException;
import com.xbank.opf.party.domain.model.EndpointPricingCategory;
import com.xbank.opf.party.domain.model.MeteringCallOutcome;
import com.xbank.opf.party.domain.model.MeteringIngestionReceipt;
import com.xbank.opf.party.domain.model.MeteringRecordState;
import com.xbank.opf.party.domain.model.PricingSchedule;
import com.xbank.opf.party.domain.model.TppUsageBillingReport;
import com.xbank.opf.party.infrastructure.adapter.out.telemetry.InMemoryAsyncApiUsageMeteringAdapter;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Tags;
import org.junit.jupiter.api.Test;

@Tags({@Tag("mvp"), @Tag("mvp3"), @Tag("OPF-74")})
class ApiUsageMeteringServiceTest {

    private static final Instant FIXED_TIME = Instant.parse("2026-12-31T10:15:30Z");

    @Test
    void classifiesEndpointsCalculatesFeesAndAggregatesAsynchronouslyWithoutHotPathQueries() {
        InMemoryAsyncApiUsageMeteringAdapter adapter = new InMemoryAsyncApiUsageMeteringAdapter();
        ApiUsageMeteringService service = new ApiUsageMeteringService(
                adapter,
                PricingSchedule.defaultUaeOpenFinanceV21(),
                500,
                100,
                true,
                false,
                Clock.fixed(FIXED_TIME, ZoneOffset.UTC)
        );

        service.recordCompletedCall(new ApiCallUsageEvent(
                "e-1", "tpp-1", "GET /open-banking/v3.1/aisp/accounts/123/balances",
                "2026-12", MeteringCallOutcome.fromStatusCode(200), 200, 14L, FIXED_TIME));
        service.recordCompletedCall(new ApiCallUsageEvent(
                "e-2", "tpp-1", "POST /open-banking/v3.1/vrp/mandates",
                "2026-12", MeteringCallOutcome.fromStatusCode(201), 201, 22L, FIXED_TIME));
        service.recordCompletedCall(new ApiCallUsageEvent(
                "e-3", "tpp-1", "POST /open-banking/v3.1/insurance/quotes",
                "2026-12", MeteringCallOutcome.fromStatusCode(201), 201, 31L, FIXED_TIME));
        service.recordCompletedCall(new ApiCallUsageEvent(
                "e-4", "tpp-1", "GET /souq/trust-framework/directory",
                "2026-12", MeteringCallOutcome.fromStatusCode(200), 200, 6L, FIXED_TIME));
        service.recordCompletedCall(new ApiCallUsageEvent(
                "e-5", "tpp-1", "POST /open-banking/v3.1/insurance/quotes",
                "2026-12", MeteringCallOutcome.fromStatusCode(422), 422, 5L, FIXED_TIME));
        service.recordCompletedCall(new ApiCallUsageEvent(
                "e-6", "tpp-1", "POST /open-banking/v3.1/insurance/quotes",
                "2026-12", MeteringCallOutcome.fromStatusCode(502), 502, 40L, FIXED_TIME));

        assertThat(adapter.hotPathQueryCount()).isZero();
        assertThat(adapter.pendingQueueDepth()).isEqualTo(6);

        TppUsageBillingReport report = service.generateBillingReport("2026-12", Optional.of("tpp-1"));
        assertThat(report.pendingAsyncEventsDrained()).isEqualTo(6);
        assertThat(report.reportState()).isEqualTo(MeteringRecordState.BOOKED);
        assertThat(report.totalCallsAcrossTpps()).isEqualTo(6L);
        assertThat(report.totalBillableCallsAcrossTpps()).isEqualTo(4L);
        // 500.00 hub + 0.05 AISP + 0.25 VRP + 0.50 Insurance + 0.00 Trust = 500.80
        assertThat(report.totalFeesAed()).isEqualByComparingTo(new BigDecimal("500.80"));
        assertThat(report.tppSummaries()).hasSize(1);
        assertThat(report.tppSummaries().get(0).endpoints())
                .extracting(line -> line.pricingCategory())
                .containsExactlyInAnyOrder(
                        EndpointPricingCategory.DATA_SHARING_AISP,
                        EndpointPricingCategory.SERVICE_INITIATION_PISP_VRP,
                        EndpointPricingCategory.VALUE_ADDED_INSURANCE_FX,
                        EndpointPricingCategory.TRUST_AND_CONNECTIVITY
                );
    }

    @Test
    void autoAsyncDrainDrainsQueuedEventsInBackgroundAndPreservesIdempotencyAfterAggregation() {
        InMemoryAsyncApiUsageMeteringAdapter adapter = new InMemoryAsyncApiUsageMeteringAdapter();
        ApiUsageMeteringService service = new ApiUsageMeteringService(
                adapter,
                PricingSchedule.defaultUaeOpenFinanceV21(),
                500,
                100,
                true
        );

        ApiCallUsageEvent event = new ApiCallUsageEvent(
                "e-auto-1", "tpp-auto", "POST /open-banking/v3.1/bulk/batches",
                "2026-12", MeteringCallOutcome.SUCCESS, 201, 19L, FIXED_TIME);

        MeteringIngestionReceipt first = service.recordCompletedCall(event);
        assertThat(first.duplicate()).isFalse();
        assertThat(first.hotPathQueryCount()).isZero();

        service.flushAsyncAggregation();
        MeteringIngestionReceipt replayAfterFlush = service.recordCompletedCall(event);
        assertThat(replayAfterFlush.duplicate()).isTrue();
        assertThat(replayAfterFlush.state()).isEqualTo(MeteringRecordState.AGGREGATED);

        TppUsageBillingReport report = service.generateBillingReport("2026-12", Optional.empty());
        assertThat(report.totalCallsAcrossTpps()).isEqualTo(1L);
        assertThat(report.totalFeesAed()).isEqualByComparingTo(new BigDecimal("500.25"));
    }

    @Test
    void enforcesValidationQueueBoundsReportLimitsAndKillSwitchFailClosed() {
        InMemoryAsyncApiUsageMeteringAdapter adapter = new InMemoryAsyncApiUsageMeteringAdapter();
        ApiUsageMeteringService disabledService = new ApiUsageMeteringService(
                adapter, PricingSchedule.defaultUaeOpenFinanceV21(), 2, 1, false, false, Clock.fixed(FIXED_TIME, ZoneOffset.UTC));

        ApiCallUsageEvent valid = new ApiCallUsageEvent(
                "e-k1", "tpp-1", "GET /open-banking/v3.1/aisp/accounts",
                "2026-12", MeteringCallOutcome.SUCCESS, 200, 10L, FIXED_TIME);

        assertThatThrownBy(() -> disabledService.recordCompletedCall(valid))
                .isInstanceOf(ApiUsageMeteringException.class)
                .extracting("httpStatus")
                .isEqualTo(503);

        assertThatThrownBy(() -> disabledService.generateBillingReport("2026-12", Optional.empty()))
                .isInstanceOf(ApiUsageMeteringException.class)
                .extracting("httpStatus")
                .isEqualTo(503);

        ApiUsageMeteringService boundedService = new ApiUsageMeteringService(
                adapter, PricingSchedule.defaultUaeOpenFinanceV21(), 2, 1, true, false, Clock.fixed(FIXED_TIME, ZoneOffset.UTC));

        boundedService.recordCompletedCall(valid);
        boundedService.recordCompletedCall(new ApiCallUsageEvent(
                "e-k2", "tpp-2", "GET /open-banking/v3.1/aisp/accounts",
                "2026-12", MeteringCallOutcome.SUCCESS, 200, 10L, FIXED_TIME));

        // Queue depth cap (maxQueueDepth = 2) fails closed with 422
        assertThatThrownBy(() -> boundedService.recordCompletedCall(new ApiCallUsageEvent(
                "e-k3", "tpp-3", "GET /open-banking/v3.1/aisp/accounts",
                "2026-12", MeteringCallOutcome.SUCCESS, 200, 10L, FIXED_TIME)))
                .isInstanceOf(ApiUsageMeteringException.class)
                .extracting("httpStatus")
                .isEqualTo(422);

        // Report item cap (maxReportItems = 1, 2 TPPs present) fails closed with 422
        assertThatThrownBy(() -> boundedService.generateBillingReport("2026-12", Optional.empty()))
                .isInstanceOf(ApiUsageMeteringException.class)
                .extracting("httpStatus")
                .isEqualTo(422);

        // Filtered single-TPP query fits inside maxReportItems = 1
        assertThat(boundedService.generateBillingReport("2026-12", Optional.of("tpp-1")).tppSummaries())
                .hasSize(1);

        // Malformed billing period on report fails closed with 400
        assertThatThrownBy(() -> boundedService.generateBillingReport("2026/12", Optional.empty()))
                .isInstanceOf(ApiUsageMeteringException.class)
                .extracting("httpStatus")
                .isEqualTo(400);

        // Domain validation branches
        assertThatThrownBy(() -> MeteringCallOutcome.fromStatusCode(99))
                .isInstanceOf(ApiUsageMeteringException.class);
        assertThatThrownBy(() -> new PricingSchedule(new BigDecimal("-1.00"), BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO))
                .isInstanceOf(ApiUsageMeteringException.class);
        assertThatThrownBy(() -> new ApiCallUsageEvent("", "tpp-1", "GET /hello", "2026-12", MeteringCallOutcome.SUCCESS, 200, 1L, FIXED_TIME))
                .isInstanceOf(ApiUsageMeteringException.class);
        assertThatThrownBy(() -> new ApiCallUsageEvent("id-1", "tpp-1", "   ", "2026-12", MeteringCallOutcome.SUCCESS, 200, 1L, FIXED_TIME))
                .isInstanceOf(ApiUsageMeteringException.class);
        assertThatThrownBy(() -> new ApiCallUsageEvent("id-1", "tpp-1", "GET /hello", "2026-12", MeteringCallOutcome.SUCCESS, 200, -1L, FIXED_TIME))
                .isInstanceOf(ApiUsageMeteringException.class);
        assertThatThrownBy(() -> new ApiCallUsageEvent("id-1", "tpp-1", "GET /hello", "2026-12", null, 200, 1L, FIXED_TIME))
                .isInstanceOf(ApiUsageMeteringException.class);
        assertThatThrownBy(() -> new ApiCallUsageEvent("id-1", "tpp-1", "GET /hello", "2026-12", MeteringCallOutcome.SUCCESS, 700, 1L, FIXED_TIME))
                .isInstanceOf(ApiUsageMeteringException.class);
        assertThatThrownBy(() -> new ApiCallUsageEvent("id-1", "tpp-1", "GET /hello", "2026-12", MeteringCallOutcome.SUCCESS, 200, 1L, null))
                .isInstanceOf(ApiUsageMeteringException.class);
    }
}
