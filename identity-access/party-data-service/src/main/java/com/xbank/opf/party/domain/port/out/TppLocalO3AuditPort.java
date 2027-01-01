package com.xbank.opf.party.domain.port.out;

import com.xbank.opf.party.domain.model.TppLocalO3AuditRecord;
import java.time.Instant;
import java.util.List;

/**
 * Outbound append-only SHA-256 hash-chained audit port for TPP local O3 operations (OPF-142).
 */
public interface TppLocalO3AuditPort {

    TppLocalO3AuditRecord append(
            String clientId,
            String action,
            TppLocalO3AuditRecord.Outcome outcome,
            String reasonCode,
            int hostedO3CallsCount,
            String actorRole,
            String interactionId,
            Instant recordedAt
    );

    List<TppLocalO3AuditRecord> findRecent(int limit);

    boolean verifyIntegrity();

    String currentHeadHash();
}
