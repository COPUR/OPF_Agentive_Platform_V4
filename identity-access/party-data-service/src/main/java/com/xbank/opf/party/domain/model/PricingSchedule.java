package com.xbank.opf.party.domain.model;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * UAE Open Finance v2.1 Commercial & Pricing Schedule in AED.
 */
public record PricingSchedule(
        BigDecimal monthlyHubAccessFeeAed,
        BigDecimal aispCallFeeAed,
        BigDecimal pispVrpCallFeeAed,
        BigDecimal valueAddedCallFeeAed,
        BigDecimal connectivityCallFeeAed
) {

    public static final String CURRENCY_AED = "AED";

    public PricingSchedule {
        validateFee("monthlyHubAccessFeeAed", monthlyHubAccessFeeAed);
        validateFee("aispCallFeeAed", aispCallFeeAed);
        validateFee("pispVrpCallFeeAed", pispVrpCallFeeAed);
        validateFee("valueAddedCallFeeAed", valueAddedCallFeeAed);
        validateFee("connectivityCallFeeAed", connectivityCallFeeAed);
    }

    public static PricingSchedule defaultUaeOpenFinanceV21() {
        return new PricingSchedule(
                new BigDecimal("500.00"),
                new BigDecimal("0.0500"),
                new BigDecimal("0.2500"),
                new BigDecimal("0.5000"),
                new BigDecimal("0.0000")
        );
    }

    public BigDecimal unitFeeFor(EndpointPricingCategory category) {
        return switch (category) {
            case DATA_SHARING_AISP -> aispCallFeeAed;
            case SERVICE_INITIATION_PISP_VRP -> pispVrpCallFeeAed;
            case VALUE_ADDED_INSURANCE_FX -> valueAddedCallFeeAed;
            case TRUST_AND_CONNECTIVITY -> connectivityCallFeeAed;
        };
    }

    public BigDecimal computeUsageFeeAed(EndpointPricingCategory category, long billableCalls) {
        if (billableCalls <= 0L) {
            return BigDecimal.ZERO.setScale(2, RoundingMode.HALF_EVEN);
        }
        return unitFeeFor(category)
                .multiply(BigDecimal.valueOf(billableCalls))
                .setScale(2, RoundingMode.HALF_EVEN);
    }

    private static void validateFee(String fieldName, BigDecimal value) {
        if (value == null || value.compareTo(BigDecimal.ZERO) < 0) {
            throw ApiUsageMeteringException.badRequest(
                    "INVALID_PRICING_SCHEDULE",
                    fieldName + " must be non-null and >= 0"
            );
        }
    }
}
