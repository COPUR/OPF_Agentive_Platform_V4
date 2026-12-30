package com.xbank.opf.party.domain.port.out;

import com.xbank.opf.party.domain.model.ConformanceRunRecord;
import java.util.List;
import java.util.Optional;

public interface ConformanceRepositoryPort {
    ConformanceRunRecord saveRun(ConformanceRunRecord run);

    Optional<ConformanceRunRecord> findRunByIdempotencyKey(String idempotencyKey);

    List<ConformanceRunRecord> listRuns(int limit);

    int countRuns();
}
