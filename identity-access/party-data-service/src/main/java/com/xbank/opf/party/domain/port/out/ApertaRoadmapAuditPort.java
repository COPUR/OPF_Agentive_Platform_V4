package com.xbank.opf.party.domain.port.out;

import com.xbank.opf.party.domain.model.ApertaRoadmapAuditRecord;
import java.time.Instant;
import java.util.List;

/**
 * Outbound append-only SHA-256 hash-chained audit port for Project Aperta roadmap governance (OPF-77).
 */
public interface ApertaRoadmapAuditPort {

    ApertaRoadmapAuditRecord append(
            String cardId,
            String action,
            ApertaRoadmapAuditRecord.Outcome outcome,
            String reasonCode,
            String actorRole,
            String interactionId,
            Instant recordedAt
    );

    List<ApertaRoadmapAuditRecord> findRecent(int limit);

    boolean verifyIntegrity();

    String currentHeadHash();
}
