package com.xbank.opf.party.infrastructure.adapter.out.persistence;

import com.xbank.opf.party.domain.model.Consent;
import com.xbank.opf.party.domain.port.out.ConsentRepositoryPort;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.atomic.AtomicBoolean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Repository;

@Repository
@ConditionalOnProperty(name = "opf.persistence.mode", havingValue = "memory", matchIfMissing = true)
public class InMemoryConsentRepository implements ConsentRepositoryPort {
    private final ConcurrentMap<String, Consent> consents = new ConcurrentHashMap<>();

    @Override
    public Consent save(Consent consent) {
        consents.put(consent.consentId(), consent);
        return consent;
    }

    @Override
    public Optional<Consent> findById(String consentId) {
        return Optional.ofNullable(consents.get(consentId));
    }

    @Override
    public boolean compareAndSet(Consent updated, long expectedVersion) {
        if (updated == null) {
            throw new IllegalArgumentException("Updated consent is required");
        }
        AtomicBoolean swapped = new AtomicBoolean(false);
        consents.compute(updated.consentId(), (id, existing) -> {
            if (existing == null || existing.version() != expectedVersion) {
                return existing;
            }
            swapped.set(true);
            return updated;
        });
        return swapped.get();
    }

    public List<Consent> snapshot(int limit) {
        return consents.values().stream().limit(Math.max(1, limit)).toList();
    }
}
