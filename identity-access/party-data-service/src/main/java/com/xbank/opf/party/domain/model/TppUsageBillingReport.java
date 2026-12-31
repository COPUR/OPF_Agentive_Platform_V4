package com.xbank.opf.party.domain.model;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/**
 * Operator billing period report across active TPPs and endpoints.
 */
public record TppUsageBillingReport(
        String reportId,
        String billingPeriod,
        String currency,
        MeteringRecordState reportState,
        int pendingAsyncEventsDrained,
        long totalCallsAcrossTpps,
        long totalBillableCallsAcrossTpps,
        BigDecimal totalFeesAed,
        List<TppBillingSummary> tppSummaries,
        Instant generatedAt
) {
    public TppUsageBillingReport {
        tppSummaries = tppSummaries == null ? List.of() : List.copyOf(tppSummaries);
    }
}
