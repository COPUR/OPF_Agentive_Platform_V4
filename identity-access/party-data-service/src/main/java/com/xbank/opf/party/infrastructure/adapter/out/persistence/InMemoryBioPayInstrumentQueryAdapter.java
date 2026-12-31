package com.xbank.opf.party.infrastructure.adapter.out.persistence;

import com.xbank.opf.party.domain.port.out.BioPayInstrumentQueryRepositoryPort;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.stereotype.Component;

@Component
public class InMemoryBioPayInstrumentQueryAdapter implements BioPayInstrumentQueryRepositoryPort {

    private final Map<String, IdempotencyRecord> store = new ConcurrentHashMap<>();

    @Override
    public Optional<IdempotencyRecord> findByIdempotencyKey(String idempotencyKey) {
        return Optional.ofNullable(store.get(idempotencyKey));
    }

    @Override
    public void saveIdempotency(IdempotencyRecord record) {
        store.put(record.idempotencyKey(), record);
    }

    @Override
    public int countQueries() {
        return store.size();
    }
}
