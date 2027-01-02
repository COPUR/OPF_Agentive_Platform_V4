package com.xbank.opf.party.infrastructure.adapter.out.persistence;

import com.xbank.opf.party.domain.model.ConsentScopeIdempotencyRecord;
import com.xbank.opf.party.domain.port.out.ConsentScopeIdempotencyPort;
import java.time.Instant;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Thread-safe bounded LRU persistence adapter enforcing client-scoped idempotency reservation,
 * canonical SHA-256 fingerprint conflict detection, TTL expiry, and bounded memory retention
 * with O(1) lookup and zero filesystem I/O (OPF-149).
 */
public class InMemoryConsentScopeIdempotencyAdapter implements ConsentScopeIdempotencyPort {

    public static final int DEFAULT_MAX_ENTRIES = 10_000;
    public static final int HARD_MAX_ENTRIES = 100_000;

    private final int maxEntries;
    private final LinkedHashMap<String, Slot> slots;
    private int committedCount = 0;

    public InMemoryConsentScopeIdempotencyAdapter() {
        this(DEFAULT_MAX_ENTRIES);
    }

    public InMemoryConsentScopeIdempotencyAdapter(int maxEntries) {
        if (maxEntries < 1 || maxEntries > HARD_MAX_ENTRIES) {
            throw new IllegalArgumentException(
                    "maxEntries must be between 1 and " + HARD_MAX_ENTRIES);
        }
        this.maxEntries = maxEntries;
        this.slots = new LinkedHashMap<>(16, 0.75f, true);
    }

    @Override
    public synchronized ReserveResult tryReserve(
            String clientId,
            String idempotencyKey,
            String payloadFingerprint,
            Instant now
    ) {
        Objects.requireNonNull(clientId, "clientId is required");
        Objects.requireNonNull(idempotencyKey, "idempotencyKey is required");
        Objects.requireNonNull(payloadFingerprint, "payloadFingerprint is required");
        Objects.requireNonNull(now, "now is required");

        String scopedKey = scopedKey(clientId, idempotencyKey);
        Slot existing = slots.get(scopedKey);
        if (existing != null) {
            if (existing.committed != null) {
                if (existing.committed.isExpiredAt(now)) {
                    slots.remove(scopedKey);
                    committedCount--;
                } else if (existing.committed.payloadFingerprint().equals(payloadFingerprint)) {
                    return new ReserveResult(
                            ReserveStatus.REPLAY_MATCH,
                            null,
                            existing.committed.payloadFingerprint(),
                            existing.committed
                    );
                } else {
                    return new ReserveResult(
                            ReserveStatus.PAYLOAD_CONFLICT,
                            null,
                            existing.committed.payloadFingerprint(),
                            existing.committed
                    );
                }
            } else {
                if (existing.inProgressFingerprint.equals(payloadFingerprint)) {
                    return new ReserveResult(
                            ReserveStatus.IN_PROGRESS_CONFLICT,
                            null,
                            existing.inProgressFingerprint,
                            null
                    );
                }
                return new ReserveResult(
                        ReserveStatus.PAYLOAD_CONFLICT,
                        null,
                        existing.inProgressFingerprint,
                        null
                );
            }
        }

        String token = "res-" + UUID.randomUUID();
        slots.put(scopedKey, Slot.inProgress(token, payloadFingerprint));
        return new ReserveResult(ReserveStatus.RESERVED, token, null, null);
    }

    @Override
    public synchronized ConsentScopeIdempotencyRecord commit(
            String clientId,
            String idempotencyKey,
            String reservationToken,
            ConsentScopeIdempotencyRecord record
    ) {
        Objects.requireNonNull(record, "record is required");
        String scopedKey = scopedKey(clientId, idempotencyKey);
        Slot current = slots.get(scopedKey);
        if (current != null && current.committed != null) {
            committedCount--;
        }
        slots.put(scopedKey, Slot.committed(record));
        committedCount++;
        evictEldestCommittedIfNeeded();
        return record;
    }

    @Override
    public synchronized void releaseReservation(
            String clientId,
            String idempotencyKey,
            String reservationToken
    ) {
        String scopedKey = scopedKey(clientId, idempotencyKey);
        Slot current = slots.get(scopedKey);
        if (current != null
                && current.committed == null
                && Objects.equals(current.reservationToken, reservationToken)) {
            slots.remove(scopedKey);
        }
    }

    @Override
    public synchronized Optional<ConsentScopeIdempotencyRecord> recordReplay(
            String clientId,
            String idempotencyKey,
            Instant replayedAt
    ) {
        String scopedKey = scopedKey(clientId, idempotencyKey);
        Slot current = slots.get(scopedKey);
        if (current == null || current.committed == null) {
            return Optional.empty();
        }
        if (current.committed.isExpiredAt(replayedAt)) {
            slots.remove(scopedKey);
            committedCount--;
            return Optional.empty();
        }
        ConsentScopeIdempotencyRecord updated = current.committed.withReplayRecorded(replayedAt);
        slots.put(scopedKey, Slot.committed(updated));
        return Optional.of(updated);
    }

    @Override
    public synchronized Optional<ConsentScopeIdempotencyRecord> find(
            String clientId,
            String idempotencyKey,
            Instant now
    ) {
        String scopedKey = scopedKey(clientId, idempotencyKey);
        Slot current = slots.get(scopedKey);
        if (current == null || current.committed == null) {
            return Optional.empty();
        }
        if (current.committed.isExpiredAt(now)) {
            slots.remove(scopedKey);
            committedCount--;
            return Optional.empty();
        }
        return Optional.of(current.committed);
    }

    @Override
    public synchronized int size() {
        return committedCount;
    }

    private void evictEldestCommittedIfNeeded() {
        if (committedCount <= maxEntries) {
            return;
        }
        Iterator<Map.Entry<String, Slot>> it = slots.entrySet().iterator();
        while (committedCount > maxEntries && it.hasNext()) {
            Map.Entry<String, Slot> entry = it.next();
            if (entry.getValue().committed != null) {
                it.remove();
                committedCount--;
            }
        }
    }

    private static String scopedKey(String clientId, String idempotencyKey) {
        return clientId.trim() + "::" + idempotencyKey.trim();
    }

    private static final class Slot {
        private final String reservationToken;
        private final String inProgressFingerprint;
        private final ConsentScopeIdempotencyRecord committed;

        private Slot(
                String reservationToken,
                String inProgressFingerprint,
                ConsentScopeIdempotencyRecord committed
        ) {
            this.reservationToken = reservationToken;
            this.inProgressFingerprint = inProgressFingerprint;
            this.committed = committed;
        }

        private static Slot inProgress(String token, String fingerprint) {
            return new Slot(token, fingerprint, null);
        }

        private static Slot committed(ConsentScopeIdempotencyRecord record) {
            return new Slot(null, null, record);
        }
    }
}
