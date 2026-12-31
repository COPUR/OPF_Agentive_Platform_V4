package com.xbank.opf.party.domain.model;

import java.math.BigDecimal;

/**
 * Per-TPP, per-endpoint aggregated API call counts and calculated UAE Open Finance v2.1 fee line.
 */
public record EndpointUsageFeeLine(
        String tppId,
        String endpoint,
        EndpointPricingCategory pricingCategory,
        long successCalls,
        long clientErrorCalls,
        long serverErrorCalls,
        long totalCalls,
        long billableCalls,
        BigDecimal unitFeeAed,
        BigDecimal usageFeeAed
) {
}
