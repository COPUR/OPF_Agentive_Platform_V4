package com.xbank.opf.party.domain.model;

import java.math.BigDecimal;
import java.util.List;

/**
 * Per-TPP billing period rollup combining hub access fee, variable endpoint usage fees, and endpoint lines.
 */
public record TppBillingSummary(
        String tppId,
        String billingPeriod,
        String currency,
        long totalCalls,
        long billableCalls,
        BigDecimal hubAccessFeeAed,
        BigDecimal variableUsageFeeAed,
        BigDecimal totalFeeAed,
        List<EndpointUsageFeeLine> endpoints
) {
    public TppBillingSummary {
        endpoints = endpoints == null ? List.of() : List.copyOf(endpoints);
    }
}
