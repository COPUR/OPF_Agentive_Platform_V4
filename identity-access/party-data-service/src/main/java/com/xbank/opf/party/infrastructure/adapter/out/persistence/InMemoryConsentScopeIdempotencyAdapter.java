package com.xbank.opf.party.infrastructure.adapter.out.persistence;

import com.xbank.opf.party.domain.model.ConsentScopeIdempotencyRecord;
import com.xbank.opf.party.domain.port.out.ConsentScopeIdempotencyPort;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.function.Supplier;
import org.springframework.stereotype.Repository;

/**
 * Thread-safe, client-scoped in-memory persistence adapter enforcing atomic idempotency resolution
 * for Open Finance consent scope enforcement (OPF-130).
 */
@Repository
public class InMemoryConsentScopeIdempotencyAdapter implements ConsentScopeIdempotencyPort {

    private final Map<String, ConsentScopeIdempotencyRecord> byClientAndKey = new HashMap<>();

    @Override
    public synchronized ResolutionResult resolveOrComputeAtomically(
            String clientId,
            String idempotencyKey,
            String payloadFingerprint,
            Supplier<ConsentScopeIdempotencyRecord> candidateSupplier
    ) {
        String scopedKey = scopedKey(clientId, idempotencyKey);
        ConsentScopeIdempotencyRecord existing = byClientAndKey.get(scopedKey);
        if (existing != null) {
            if (existing.payloadFingerprint().equals(payloadFingerprint)) {
                return new ResolutionResult(ResolutionStatus.IDEMPOTENT_REPLAY_MATCH, existing);
            }
            return new ResolutionResult(ResolutionStatus.IDEMPOTENCY_PAYLOAD_CONFLICT, existing);
        }
        ConsentScopeIdempotencyRecord created = candidateSupplier.get();
        byClientAndKey.put(scopedKey, created);
        return new ResolutionResult(ResolutionStatus.RECORDED, created);
    }

    @Override
    public synchronized Optional<ConsentScopeIdempotencyRecord> findByClientAndKey(
            String clientId,
            String idempotencyKey
    ) {
        return Optional.ofNullable(byClientAndKey.get(scopedKey(clientId, idempotencyKey)));
    }

    private static String scopedKey(String clientId, String idempotencyKey) {
        return clientId + "::" + idempotencyKey;
    }
}
