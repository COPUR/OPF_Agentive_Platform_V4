package com.xbank.opf.party.domain.model;

import java.time.Instant;
import java.util.Locale;

/**
 * Immutable LFI API Hub tenant registration for a specific customer segment (Retail, SME, or Corporate).
 */
public record LfiSegmentTenant(
        String tenantId,
        String lfiCode,
        LfiCustomerSegment segment,
        String apiHubBaseUri,
        String copEndpointUri,
        String accountsEndpointUri,
        boolean active,
        Instant registeredAt
) {

    public LfiSegmentTenant {
        tenantId = requireText("tenantId", tenantId);
        lfiCode = requireText("lfiCode", lfiCode).toUpperCase(Locale.ROOT);
        if (segment == null) {
            throw MultiSegmentLfiException.badRequest("INVALID_MULTI_SEGMENT_REQUEST", "segment is required");
        }
        apiHubBaseUri = requireHttpsUri("apiHubBaseUri", apiHubBaseUri);
        copEndpointUri = requireHttpsUri("copEndpointUri", copEndpointUri);
        accountsEndpointUri = requireHttpsUri("accountsEndpointUri", accountsEndpointUri);
        if (registeredAt == null) {
            throw MultiSegmentLfiException.badRequest("INVALID_MULTI_SEGMENT_REQUEST", "registeredAt is required");
        }
    }

    public String payloadFingerprint() {
        return lfiCode + "|" + tenantId + "|" + segment.name() + "|" + apiHubBaseUri + "|" + active;
    }

    private static String requireText(String field, String value) {
        if (value == null || value.isBlank()) {
            throw MultiSegmentLfiException.badRequest("INVALID_MULTI_SEGMENT_REQUEST", field + " must not be blank");
        }
        return value.trim();
    }

    private static String requireHttpsUri(String field, String value) {
        String trimmed = requireText(field, value);
        if (!trimmed.toLowerCase(Locale.ROOT).startsWith("https://")) {
            throw MultiSegmentLfiException.badRequest(
                    "INVALID_MULTI_SEGMENT_REQUEST",
                    field + " must use https://"
            );
        }
        return trimmed;
    }
}
