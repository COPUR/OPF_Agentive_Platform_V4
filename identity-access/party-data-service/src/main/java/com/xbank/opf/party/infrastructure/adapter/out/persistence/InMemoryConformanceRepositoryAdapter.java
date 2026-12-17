package com.xbank.opf.party.infrastructure.adapter.out.persistence;

import com.xbank.opf.party.domain.model.ConformanceRunRecord;
import com.xbank.opf.party.domain.port.out.ConformanceRepositoryPort;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.stereotype.Repository;

/**
 * OPF-31 (OF-24): Bounded thread-safe repository adapter for Al Tareq conformance runs.
 */
@Repository
public class InMemoryConformanceRepositoryAdapter implements ConformanceRepositoryPort {

    private final Map<String, ConformanceRunRecord> runs = new ConcurrentHashMap<>();
    private final Map<String, String> idempotencyIndex = new ConcurrentHashMap<>();

    @Override
    public ConformanceRunRecord saveRun(ConformanceRunRecord run) {
        runs.put(run.runId(), run);
        idempotencyIndex.put(run.idempotencyKey(), run.runId());
        return run;
    }

    @Override
    public Optional<ConformanceRunRecord> findRunByIdempotencyKey(String idempotencyKey) {
        String id = idempotencyIndex.get(idempotencyKey);
        return id == null ? Optional.empty() : Optional.ofNullable(runs.get(id));
    }

    @Override
    public List<ConformanceRunRecord> listRuns(int limit) {
        return runs.values().stream()
                .sorted(Comparator.comparing(ConformanceRunRecord::executedAt).thenComparing(ConformanceRunRecord::runId))
                .limit(Math.max(1, limit))
                .toList();
    }

    @Override
    public int countRuns() {
        return runs.size();
    }
}
