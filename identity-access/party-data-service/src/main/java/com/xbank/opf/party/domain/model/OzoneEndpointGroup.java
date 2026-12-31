package com.xbank.opf.party.domain.model;

import java.util.Locale;

/**
 * Functional Ozone Connect v2.1 endpoint families tracked against service-level targets.
 */
public enum OzoneEndpointGroup {
    CONNECTIVITY,
    ACCOUNTS_AISP,
    PAYMENTS_PISP_VRP,
    CONSENT_AND_EVENTS,
    VALUE_ADDED;

    public static OzoneEndpointGroup classify(String endpoint) {
        if (endpoint == null || endpoint.isBlank()) {
            throw OzoneSloException.badRequest("INVALID_OZONE_SAMPLE", "endpoint must not be blank");
        }
        String normalized = endpoint.trim().toLowerCase(Locale.ROOT);
        int spaceIdx = normalized.indexOf(' ');
        String path = spaceIdx > 0 ? normalized.substring(spaceIdx + 1).trim() : normalized;

        if (path.startsWith("/hello") || path.startsWith("/echo-cert")) {
            return CONNECTIVITY;
        }
        if (path.startsWith("/open-banking/v3.1/aisp/") || path.startsWith("/accounts")) {
            return ACCOUNTS_AISP;
        }
        if (path.startsWith("/open-banking/v3.1/pisp/")
                || path.startsWith("/open-banking/v3.1/vrp/")
                || path.startsWith("/open-banking/v3.1/bulk/")
                || path.startsWith("/payments")) {
            return PAYMENTS_PISP_VRP;
        }
        if (path.startsWith("/consent") || path.startsWith("/internal/sca/consent")) {
            return CONSENT_AND_EVENTS;
        }
        return VALUE_ADDED;
    }
}
