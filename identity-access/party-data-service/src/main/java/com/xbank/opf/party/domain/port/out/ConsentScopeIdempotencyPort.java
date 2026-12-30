package com.xbank.opf.party.domain.port.out;

import com.xbank.opf.party.domain.model.ConsentScopeIdempotencyRecord;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * Outbound port providing atomic, client-scoped idempotency resolution for Open Finance
 * consent scope enforcement decisions (OPF-130).
 */
public interface ConsentScopeIdempotencyPort {

    enum ResolutionStatus {
        RECORDED,
        IDEMPOTENT_REPLAY_MATCH,
        IDEMPOTENCY_PAYLOAD_CONFLICT
    }

    record ResolutionResult(
            ResolutionStatus status,
            ConsentScopeIdempotencyRecord record
    ) {
    }

    ResolutionResult resolveOrComputeAtomically(
            String clientId,
            String idempotencyKey,
            String payloadFingerprint,
            Supplier<ConsentScopeIdempotencyRecord> candidateSupplier
    );

    Optional<ConsentScopeIdempotencyRecord> findByClientAndKey(String clientId, String idempotencyKey);
}
