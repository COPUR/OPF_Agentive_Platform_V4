package com.xbank.opf.party.application.service;

import com.xbank.opf.party.application.port.in.ManageApiUsageMeteringUseCase;
import com.xbank.opf.party.domain.model.ApiCallUsageEvent;
import com.xbank.opf.party.domain.model.ApiUsageMeteringException;
import com.xbank.opf.party.domain.model.EndpointPricingCategory;
import com.xbank.opf.party.domain.model.EndpointUsageFeeLine;
import com.xbank.opf.party.domain.model.MeteringIngestionReceipt;
import com.xbank.opf.party.domain.model.MeteringRecordState;
import com.xbank.opf.party.domain.model.PricingSchedule;
import com.xbank.opf.party.domain.model.TppBillingSummary;
import com.xbank.opf.party.domain.model.TppUsageBillingReport;
import com.xbank.opf.party.domain.port.out.ApiUsageMeteringPort;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Pure Java 25 application service for UAE Open Finance v2.1 API usage metering,
 * commercial fee calculation, and operator TPP billing reports.
 */
public final class ApiUsageMeteringService implements ManageApiUsageMeteringUseCase {

    private final ApiUsageMeteringPort meteringPort;
    private final PricingSchedule pricingSchedule;
    private final int maxQueueDepth;
    private final int maxReportItems;
    private final boolean enabled;
    private final boolean autoAsyncDrain;
    private final Clock clock;

    public ApiUsageMeteringService(
            ApiUsageMeteringPort meteringPort,
            PricingSchedule pricingSchedule,
            int maxQueueDepth,
            int maxReportItems,
            boolean enabled
    ) {
        this(meteringPort, pricingSchedule, maxQueueDepth, maxReportItems, enabled, true, Clock.systemUTC());
    }

    public ApiUsageMeteringService(
            ApiUsageMeteringPort meteringPort,
            PricingSchedule pricingSchedule,
            int maxQueueDepth,
            int maxReportItems,
            boolean enabled,
            boolean autoAsyncDrain,
            Clock clock
    ) {
        this.meteringPort = Objects.requireNonNull(meteringPort, "meteringPort");
        this.pricingSchedule = Objects.requireNonNull(pricingSchedule, "pricingSchedule");
        if (maxQueueDepth < 1) {
            throw new IllegalArgumentException("maxQueueDepth must be >= 1");
        }
        if (maxReportItems < 1) {
            throw new IllegalArgumentException("maxReportItems must be >= 1");
        }
        this.maxQueueDepth = maxQueueDepth;
        this.maxReportItems = maxReportItems;
        this.enabled = enabled;
        this.autoAsyncDrain = autoAsyncDrain;
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    @Override
    public MeteringIngestionReceipt recordCompletedCall(ApiCallUsageEvent event) {
        ensureEnabled();
        if (event == null) {
            throw ApiUsageMeteringException.badRequest("INVALID_METERING_EVENT", "Metering event is required");
        }
        ApiUsageMeteringPort.EnqueueOutcome outcome = meteringPort.enqueueCompletedCall(event, maxQueueDepth);
        if (!outcome.duplicate() && autoAsyncDrain) {
            Thread.ofVirtual().name("opf-74-metering-drain").start(meteringPort::drainPendingEvents);
        }
        return new MeteringIngestionReceipt(
                event.eventId(),
                event.tppId(),
                event.endpoint(),
                event.billingPeriod(),
                event.outcome(),
                outcome.state(),
                outcome.duplicate(),
                0,
                clock.instant()
        );
    }

    @Override
    public int flushAsyncAggregation() {
        ensureEnabled();
        return meteringPort.drainPendingEvents();
    }

    @Override
    public TppUsageBillingReport generateBillingReport(String billingPeriod, Optional<String> tppIdFilter) {
        ensureEnabled();
        String normalizedPeriod = ApiCallUsageEvent.validateBillingPeriod(billingPeriod);
        Optional<String> normalizedTppFilter = (tppIdFilter == null ? Optional.<String>empty() : tppIdFilter)
                .map(String::trim)
                .filter(s -> !s.isEmpty());

        int drainedCount = meteringPort.drainPendingEvents();
        List<ApiUsageMeteringPort.AggregatedEndpointCounts> rollups =
                meteringPort.readPeriodRollups(normalizedPeriod, normalizedTppFilter);

        Map<String, List<EndpointUsageFeeLine>> linesByTpp = new LinkedHashMap<>();
        for (ApiUsageMeteringPort.AggregatedEndpointCounts row : rollups) {
            EndpointPricingCategory category = EndpointPricingCategory.classifyEndpoint(row.endpoint());
            long totalCalls = row.successCalls() + row.clientErrorCalls() + row.serverErrorCalls();
            long billableCalls = row.successCalls();
            BigDecimal unitFee = pricingSchedule.unitFeeFor(category);
            BigDecimal usageFee = pricingSchedule.computeUsageFeeAed(category, billableCalls);
            linesByTpp.computeIfAbsent(row.tppId(), k -> new ArrayList<>())
                    .add(new EndpointUsageFeeLine(
                            row.tppId(),
                            row.endpoint(),
                            category,
                            row.successCalls(),
                            row.clientErrorCalls(),
                            row.serverErrorCalls(),
                            totalCalls,
                            billableCalls,
                            unitFee,
                            usageFee
                    ));
        }

        if (linesByTpp.size() > maxReportItems) {
            throw ApiUsageMeteringException.limitExceeded(
                    "METERING_REPORT_LIMIT_EXCEEDED",
                    "TPP report item count " + linesByTpp.size() + " exceeds maxReportItems=" + maxReportItems
            );
        }

        List<TppBillingSummary> summaries = new ArrayList<>(linesByTpp.size());
        long totalCallsAll = 0L;
        long totalBillableAll = 0L;
        BigDecimal totalFeesAll = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_EVEN);

        for (Map.Entry<String, List<EndpointUsageFeeLine>> entry : linesByTpp.entrySet()) {
            String tppId = entry.getKey();
            List<EndpointUsageFeeLine> lines = entry.getValue();
            long tppTotalCalls = 0L;
            long tppBillableCalls = 0L;
            BigDecimal variableFee = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_EVEN);
            for (EndpointUsageFeeLine line : lines) {
                tppTotalCalls += line.totalCalls();
                tppBillableCalls += line.billableCalls();
                variableFee = variableFee.add(line.usageFeeAed());
            }
            BigDecimal hubFee = pricingSchedule.monthlyHubAccessFeeAed().setScale(2, RoundingMode.HALF_EVEN);
            BigDecimal tppTotalFee = hubFee.add(variableFee).setScale(2, RoundingMode.HALF_EVEN);

            summaries.add(new TppBillingSummary(
                    tppId,
                    normalizedPeriod,
                    PricingSchedule.CURRENCY_AED,
                    tppTotalCalls,
                    tppBillableCalls,
                    hubFee,
                    variableFee,
                    tppTotalFee,
                    lines
            ));

            totalCallsAll += tppTotalCalls;
            totalBillableAll += tppBillableCalls;
            totalFeesAll = totalFeesAll.add(tppTotalFee);
        }

        String reportId = "rep-" + normalizedPeriod + "-" + UUID.randomUUID().toString().substring(0, 8);
        return new TppUsageBillingReport(
                reportId,
                normalizedPeriod,
                PricingSchedule.CURRENCY_AED,
                MeteringRecordState.BOOKED,
                drainedCount,
                totalCallsAll,
                totalBillableAll,
                totalFeesAll,
                summaries,
                clock.instant()
        );
    }

    private void ensureEnabled() {
        if (!enabled) {
            throw ApiUsageMeteringException.disabled("API usage metering and TPP reporting is disabled by configuration");
        }
    }
}
