package com.xbank.opf.party.domain.model;

import java.math.BigDecimal;

/**
 * Configurable UAE Open Finance v2.1 AML/fraud decision thresholds and hot-path I/O budget.
 */
public record AmlFraudPolicyThresholds(
        int stepUpThreshold,
        int manualReviewThreshold,
        BigDecimal highValueAmountAed,
        int maxHotPathIoOps
) {

    public AmlFraudPolicyThresholds {
        if (stepUpThreshold < 0 || stepUpThreshold >= 100) {
            throw AmlFraudMonitoringException.badRequest(
                    "INVALID_AML_POLICY",
                    "stepUpThreshold must be in [0, 99]"
            );
        }
        if (manualReviewThreshold <= stepUpThreshold || manualReviewThreshold > 100) {
            throw AmlFraudMonitoringException.badRequest(
                    "INVALID_AML_POLICY",
                    "manualReviewThreshold must be in (stepUpThreshold, 100]"
            );
        }
        if (highValueAmountAed == null || highValueAmountAed.compareTo(BigDecimal.ZERO) <= 0) {
            throw AmlFraudMonitoringException.badRequest(
                    "INVALID_AML_POLICY",
                    "highValueAmountAed must be > 0"
            );
        }
        if (maxHotPathIoOps < 1) {
            throw AmlFraudMonitoringException.badRequest(
                    "INVALID_AML_POLICY",
                    "maxHotPathIoOps must be >= 1"
            );
        }
    }

    public static AmlFraudPolicyThresholds defaultUaeOpenFinanceV21() {
        return new AmlFraudPolicyThresholds(50, 80, new BigDecimal("10000.00"), 1);
    }
}
