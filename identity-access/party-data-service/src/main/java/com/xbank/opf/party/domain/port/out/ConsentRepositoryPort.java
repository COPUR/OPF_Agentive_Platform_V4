package com.xbank.opf.party.domain.port.out;

import com.xbank.opf.party.domain.model.Consent;
import java.util.Optional;

public interface ConsentRepositoryPort {
    Consent save(Consent consent);

    Optional<Consent> findById(String consentId);

    /**
     * Atomically replaces the stored consent only if its current version equals {@code expectedVersion}.
     */
    default boolean compareAndSet(Consent updated, long expectedVersion) {
        if (updated == null) {
            throw new IllegalArgumentException("Updated consent is required");
        }
        Optional<Consent> existing = findById(updated.consentId());
        if (existing.isEmpty() || existing.get().version() != expectedVersion) {
            return false;
        }
        save(updated);
        return true;
    }
}
