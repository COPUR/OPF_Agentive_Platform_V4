package com.xbank.opf.party.domain.port.out;

import com.xbank.opf.party.domain.model.ConsentScopeIdempotencyRecord;
import java.time.Instant;
import java.util.Optional;

/**
 * Outbound hexagonal port for bounded, client-scoped idempotency reservation, atomic commit,
 * replay recording, and expiry-aware lookup for Open Finance consent scope enforcement (OPF-149).
 */
public interface ConsentScopeIdempotencyPort {

    enum ReserveStatus {
        RESERVED,
        REPLAY_MATCH,
        PAYLOAD_CONFLICT,
        IN_PROGRESS_CONFLICT
    }

    record ReserveResult(
            ReserveStatus status,
            String reservationToken,
            String existingFingerprint,
            ConsentScopeIdempotencyRecord existingRecord
    ) {
    }

    ReserveResult tryReserve(
            String clientId,
            String idempotencyKey,
            String payloadFingerprint,
            Instant now
    );

    ConsentScopeIdempotencyRecord commit(
            String clientId,
            String idempotencyKey,
            String reservationToken,
            ConsentScopeIdempotencyRecord record
    );

    void releaseReservation(String clientId, String idempotencyKey, String reservationToken);

    Optional<ConsentScopeIdempotencyRecord> recordReplay(
            String clientId,
            String idempotencyKey,
            Instant replayedAt
    );

    Optional<ConsentScopeIdempotencyRecord> find(
            String clientId,
            String idempotencyKey,
            Instant now
    );

    int size();

    static ConsentScopeIdempotencyPort noop() {
        return new ConsentScopeIdempotencyPort() {
            @Override
            public ReserveResult tryReserve(
                    String clientId,
                    String idempotencyKey,
                    String payloadFingerprint,
                    Instant now
            ) {
                return new ReserveResult(ReserveStatus.RESERVED, "noop-token", null, null);
            }

            @Override
            public ConsentScopeIdempotencyRecord commit(
                    String clientId,
                    String idempotencyKey,
                    String reservationToken,
                    ConsentScopeIdempotencyRecord record
            ) {
                return record;
            }

            @Override
            public void releaseReservation(String clientId, String idempotencyKey, String reservationToken) {
                // Intentionally empty no-op idempotency store for legacy service callers.
            }

            @Override
            public Optional<ConsentScopeIdempotencyRecord> recordReplay(
                    String clientId,
                    String idempotencyKey,
                    Instant replayedAt
            ) {
                return Optional.empty();
            }

            @Override
            public Optional<ConsentScopeIdempotencyRecord> find(
                    String clientId,
                    String idempotencyKey,
                    Instant now
            ) {
                return Optional.empty();
            }

            @Override
            public int size() {
                return 0;
            }
        };
    }
}
