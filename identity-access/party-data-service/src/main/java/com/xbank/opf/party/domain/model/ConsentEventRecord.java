package com.xbank.opf.party.domain.model;

import java.time.Instant;
import java.util.List;

/**
 * Local LFI consent lifecycle Control Record synchronised from Ozone Connect consent event notifications.
 */
public record ConsentEventRecord(
        String consentId,
        String tppClientId,
        String consentType,
        ConsentLifecycleState state,
        List<String> permissions,
        Instant expiresAt,
        String lastEventId,
        String reason,
        Instant updatedAt
) {
    public ConsentEventRecord {
        permissions = permissions == null ? List.of() : List.copyOf(permissions);
    }
}
