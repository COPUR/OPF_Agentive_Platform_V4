package com.xbank.opf.party.domain.model;

import java.util.Locale;

/**
 * UAE Open Finance v2.1 Commercial & Pricing Model endpoint fee categories.
 */
public enum EndpointPricingCategory {
    DATA_SHARING_AISP,
    SERVICE_INITIATION_PISP_VRP,
    VALUE_ADDED_INSURANCE_FX,
    TRUST_AND_CONNECTIVITY;

    public static EndpointPricingCategory classifyEndpoint(String endpoint) {
        if (endpoint == null || endpoint.isBlank()) {
            throw ApiUsageMeteringException.badRequest("INVALID_METERING_EVENT", "Endpoint must not be blank");
        }
        String normalized = endpoint.trim().toLowerCase(Locale.ROOT);
        int spaceIdx = normalized.indexOf(' ');
        String pathPart = spaceIdx > 0 ? normalized.substring(spaceIdx + 1).trim() : normalized;

        if (pathPart.startsWith("/open-banking/v3.1/aisp/")) {
            return DATA_SHARING_AISP;
        }
        if (pathPart.startsWith("/open-banking/v3.1/pisp/")
                || pathPart.startsWith("/open-banking/v3.1/vrp/")
                || pathPart.startsWith("/open-banking/v3.1/bulk/")) {
            return SERVICE_INITIATION_PISP_VRP;
        }
        if (pathPart.startsWith("/open-banking/v3.1/insurance/")
                || pathPart.startsWith("/open-banking/v3.1/fx/")) {
            return VALUE_ADDED_INSURANCE_FX;
        }
        return TRUST_AND_CONNECTIVITY;
    }
}
