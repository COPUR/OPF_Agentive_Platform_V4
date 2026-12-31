package com.xbank.opf.party.domain.model;

/**
 * Published UAE Open Finance v2.1 service-level policy targets for Ozone Connect endpoints.
 */
public record OzoneServiceLevelPolicy(
        double minAvailabilityPct,
        long maxP95ResponseTimeMs,
        double maxErrorRatePct,
        double minDataQualityPct
) {

    public OzoneServiceLevelPolicy {
        if (minAvailabilityPct <= 0.0 || minAvailabilityPct > 100.0) {
            throw OzoneSloException.badRequest(
                    "INVALID_OZONE_SLO_POLICY",
                    "minAvailabilityPct must be in (0, 100]"
            );
        }
        if (maxP95ResponseTimeMs < 1L) {
            throw OzoneSloException.badRequest(
                    "INVALID_OZONE_SLO_POLICY",
                    "maxP95ResponseTimeMs must be >= 1"
            );
        }
        if (maxErrorRatePct < 0.0 || maxErrorRatePct > 100.0) {
            throw OzoneSloException.badRequest(
                    "INVALID_OZONE_SLO_POLICY",
                    "maxErrorRatePct must be in [0, 100]"
            );
        }
        if (minDataQualityPct <= 0.0 || minDataQualityPct > 100.0) {
            throw OzoneSloException.badRequest(
                    "INVALID_OZONE_SLO_POLICY",
                    "minDataQualityPct must be in (0, 100]"
            );
        }
    }

    public static OzoneServiceLevelPolicy defaultUaeOpenFinanceV21() {
        return new OzoneServiceLevelPolicy(99.50, 750L, 0.50, 99.90);
    }
}
