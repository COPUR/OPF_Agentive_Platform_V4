package com.xbank.opf.party.infrastructure.adapter.out.persistence;

import com.xbank.opf.party.domain.model.TppLocalO3AuditRecord;
import com.xbank.opf.party.domain.port.out.TppLocalO3AuditPort;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * Thread-safe append-only SHA-256 hash-chained audit ledger for TPP local O3 operations (OPF-142).
 */
@Component
public class InMemoryTppLocalO3AuditAdapter implements TppLocalO3AuditPort {

    private final List<TppLocalO3AuditRecord> records = new ArrayList<>();
    private final Object lock = new Object();

    @Override
    public TppLocalO3AuditRecord append(
            String clientId,
            String action,
            TppLocalO3AuditRecord.Outcome outcome,
            String reasonCode,
            int hostedO3CallsCount,
            String actorRole,
            String interactionId,
            Instant recordedAt
    ) {
        synchronized (lock) {
            long seq = records.size() + 1L;
            String prevHash = records.isEmpty()
                    ? TppLocalO3AuditRecord.GENESIS_HASH
                    : records.getLast().entryHash();
            TppLocalO3AuditRecord entry = TppLocalO3AuditRecord.create(
                    seq,
                    "o3aud-" + UUID.randomUUID(),
                    clientId,
                    action,
                    outcome,
                    reasonCode,
                    hostedO3CallsCount,
                    actorRole,
                    interactionId,
                    prevHash,
                    recordedAt
            );
            records.add(entry);
            return entry;
        }
    }

    @Override
    public List<TppLocalO3AuditRecord> findRecent(int limit) {
        int bounded = Math.max(1, limit);
        synchronized (lock) {
            int size = records.size();
            int from = Math.max(0, size - bounded);
            return List.copyOf(records.subList(from, size));
        }
    }

    @Override
    public boolean verifyIntegrity() {
        synchronized (lock) {
            return TppLocalO3AuditRecord.verifyChain(records);
        }
    }

    @Override
    public String currentHeadHash() {
        synchronized (lock) {
            return records.isEmpty()
                    ? TppLocalO3AuditRecord.GENESIS_HASH
                    : records.getLast().entryHash();
        }
    }
}
