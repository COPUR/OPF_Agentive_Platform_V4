package com.xbank.opf.party.domain.model;

import java.time.Instant;
import java.util.Locale;

/**
 * Segment-bound Open Finance consent Control Record restricting account visibility to one authorised LFI segment.
 */
public record SegmentBoundConsent(
        String consentId,
        String lfiCode,
        String tenantId,
        LfiCustomerSegment authorisedSegment,
        String psuId,
        String tppId,
        SegmentConsentState state,
        Instant expiresAt,
        Instant createdAt
) {

    public SegmentBoundConsent {
        consentId = requireText("consentId", consentId);
        lfiCode = requireText("lfiCode", lfiCode).toUpperCase(Locale.ROOT);
        tenantId = requireText("tenantId", tenantId);
        if (authorisedSegment == null) {
            throw MultiSegmentLfiException.badRequest("INVALID_MULTI_SEGMENT_REQUEST", "authorisedSegment is required");
        }
        psuId = requireText("psuId", psuId);
        tppId = requireText("tppId", tppId);
        if (state == null) {
            throw MultiSegmentLfiException.badRequest("INVALID_MULTI_SEGMENT_REQUEST", "state is required");
        }
        if (expiresAt == null || createdAt == null) {
            throw MultiSegmentLfiException.badRequest("INVALID_MULTI_SEGMENT_REQUEST", "timestamps are required");
        }
    }

    public boolean isActiveAt(Instant now) {
        return state == SegmentConsentState.AUTHORISED && expiresAt.isAfter(now);
    }

    private static String requireText(String field, String value) {
        if (value == null || value.isBlank()) {
            throw MultiSegmentLfiException.badRequest("INVALID_MULTI_SEGMENT_REQUEST", field + " must not be blank");
        }
        return value.trim();
    }
}
