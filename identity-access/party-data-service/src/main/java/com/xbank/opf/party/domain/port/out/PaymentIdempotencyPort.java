package com.xbank.opf.party.domain.port.out;

import com.xbank.opf.party.domain.model.PaymentIdempotencyRecord;
import java.time.Instant;
import java.util.Optional;

/**
 * Outbound hexagonal port for bounded, client-scoped payment initiation idempotency reservation,
 * reservation-owned commit, replay recording, and expiry-aware lookup (OPF-151).
 */
public interface PaymentIdempotencyPort {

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
            PaymentIdempotencyRecord existingRecord
    ) {
    }

    ReserveResult tryReserve(
            String clientId,
            String idempotencyKey,
            String payloadFingerprint,
            Instant now
    );

    PaymentIdempotencyRecord commit(
            String clientId,
            String idempotencyKey,
            String reservationToken,
            PaymentIdempotencyRecord record
    );

    void releaseReservation(String clientId, String idempotencyKey, String reservationToken);

    Optional<PaymentIdempotencyRecord> recordReplay(
            String clientId,
            String idempotencyKey,
            Instant replayedAt
    );

    Optional<PaymentIdempotencyRecord> find(
            String clientId,
            String idempotencyKey,
            Instant now
    );

    int size();

    static PaymentIdempotencyPort noop() {
        return new PaymentIdempotencyPort() {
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
            public PaymentIdempotencyRecord commit(
                    String clientId,
                    String idempotencyKey,
                    String reservationToken,
                    PaymentIdempotencyRecord record
            ) {
                return record;
            }

            @Override
            public void releaseReservation(String clientId, String idempotencyKey, String reservationToken) {
                // Intentionally empty no-op idempotency store for legacy service callers.
            }

            @Override
            public Optional<PaymentIdempotencyRecord> recordReplay(
                    String clientId,
                    String idempotencyKey,
                    Instant replayedAt
            ) {
                return Optional.empty();
            }

            @Override
            public Optional<PaymentIdempotencyRecord> find(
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
