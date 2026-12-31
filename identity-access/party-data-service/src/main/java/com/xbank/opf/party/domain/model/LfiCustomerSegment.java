package com.xbank.opf.party.domain.model;

import java.util.Locale;

/**
 * UAE Open Finance v2.1 LFI API Hub customer segments.
 */
public enum LfiCustomerSegment {
    RETAIL,
    SME,
    CORPORATE;

    public static LfiCustomerSegment parse(String raw) {
        if (raw == null || raw.isBlank()) {
            throw MultiSegmentLfiException.badRequest("INVALID_MULTI_SEGMENT_REQUEST", "segment must not be blank");
        }
        try {
            return LfiCustomerSegment.valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            throw MultiSegmentLfiException.badRequest(
                    "INVALID_MULTI_SEGMENT_REQUEST",
                    "Unsupported LFI customer segment: " + raw
            );
        }
    }
}
