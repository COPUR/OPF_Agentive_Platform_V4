package com.xbank.opf.party.infrastructure.adapter.out.persistence;

import com.xbank.opf.party.domain.model.BulkPayrollBatch;
import com.xbank.opf.party.domain.port.out.BulkBatchRepositoryPort;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import org.springframework.stereotype.Repository;

@Repository
public class InMemoryBulkBatchRepositoryAdapter implements BulkBatchRepositoryPort {

    private final ConcurrentMap<String, BulkPayrollBatch> batches = new ConcurrentHashMap<>();

    @Override
    public BulkPayrollBatch saveBatch(BulkPayrollBatch batch) {
        batches.put(batch.batchId(), batch);
        return batch;
    }

    @Override
    public boolean compareAndSetBatch(BulkPayrollBatch updated, long expectedVersion) {
        BulkPayrollBatch existing = batches.get(updated.batchId());
        if (existing == null || existing.version() != expectedVersion) {
            return false;
        }
        return batches.replace(updated.batchId(), existing, updated);
    }

    @Override
    public Optional<BulkPayrollBatch> findBatchById(String batchId) {
        return Optional.ofNullable(batches.get(batchId));
    }

    @Override
    public Optional<BulkPayrollBatch> findBatchByIdempotencyKey(String consentId, String idempotencyKey) {
        return batches.values().stream()
                .filter(b -> b.consentId().equals(consentId) && b.idempotencyKey().equals(idempotencyKey))
                .findFirst();
    }

    @Override
    public List<BulkPayrollBatch> findBatchesByConsent(String consentId, int limit) {
        return batches.values().stream()
                .filter(b -> b.consentId().equals(consentId))
                .sorted(Comparator.comparing(BulkPayrollBatch::createdAt).thenComparing(BulkPayrollBatch::batchId))
                .limit(Math.max(1, limit))
                .toList();
    }
}
