package com.xbank.opf.party.domain.port.out;

import com.xbank.opf.party.domain.model.BulkPayrollBatch;
import java.util.List;
import java.util.Optional;

public interface BulkBatchRepositoryPort {

    BulkPayrollBatch saveBatch(BulkPayrollBatch batch);

    boolean compareAndSetBatch(BulkPayrollBatch updated, long expectedVersion);

    Optional<BulkPayrollBatch> findBatchById(String batchId);

    Optional<BulkPayrollBatch> findBatchByIdempotencyKey(String consentId, String idempotencyKey);

    List<BulkPayrollBatch> findBatchesByConsent(String consentId, int limit);
}
