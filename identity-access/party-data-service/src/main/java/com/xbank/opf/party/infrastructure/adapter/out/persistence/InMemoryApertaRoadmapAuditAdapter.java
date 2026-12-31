package com.xbank.opf.party.infrastructure.adapter.out.persistence;

import com.xbank.opf.party.domain.model.ApertaRoadmapAuditRecord;
import com.xbank.opf.party.domain.port.out.ApertaRoadmapAuditPort;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * Thread-safe append-only SHA-256 hash-chained audit ledger for Project Aperta roadmap governance (OPF-77).
 */
@Component
public class InMemoryApertaRoadmapAuditAdapter implements ApertaRoadmapAuditPort {

    private final List<ApertaRoadmapAuditRecord> ledger = new ArrayList<>();
    private String headHash = ApertaRoadmapAuditRecord.GENESIS_HASH;

    @Override
    public synchronized ApertaRoadmapAuditRecord append(
            String cardId,
            String action,
            ApertaRoadmapAuditRecord.Outcome outcome,
            String reasonCode,
            String actorRole,
            String interactionId,
            Instant recordedAt
    ) {
        long sequence = ledger.size() + 1L;
        String auditId = "aperta-aud-" + UUID.randomUUID();
        String previous = headHash;
        String entryHash = ApertaRoadmapAuditRecord.computeHash(
                sequence,
                auditId,
                cardId,
                action,
                outcome,
                reasonCode,
                actorRole,
                interactionId,
                previous,
                recordedAt
        );
        ApertaRoadmapAuditRecord record = new ApertaRoadmapAuditRecord(
                sequence,
                auditId,
                cardId,
                action,
                outcome,
                reasonCode,
                actorRole,
                interactionId,
                previous,
                entryHash,
                recordedAt
        );
        ledger.add(record);
        headHash = entryHash;
        return record;
    }

    @Override
    public synchronized List<ApertaRoadmapAuditRecord> findRecent(int limit) {
        if (limit < 1 || ledger.isEmpty()) {
            return List.of();
        }
        int fromIndex = Math.max(0, ledger.size() - limit);
        List<ApertaRoadmapAuditRecord> slice = new ArrayList<>(ledger.subList(fromIndex, ledger.size()));
        Collections.reverse(slice);
        return List.copyOf(slice);
    }

    @Override
    public synchronized boolean verifyIntegrity() {
        String expectedPrev = ApertaRoadmapAuditRecord.GENESIS_HASH;
        for (int i = 0; i < ledger.size(); i++) {
            ApertaRoadmapAuditRecord entry = ledger.get(i);
            if (entry.sequence() != i + 1L || !entry.verifyLink(expectedPrev)) {
                return false;
            }
            expectedPrev = entry.entryHash();
        }
        return headHash.equals(expectedPrev);
    }

    @Override
    public synchronized String currentHeadHash() {
        return headHash;
    }
}
