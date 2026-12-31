package com.xbank.opf.party.domain.port.out;

import com.xbank.opf.party.domain.model.BioPayInstrumentQueryResult;
import java.util.Optional;

/**
 * Bounded non-biometric idempotency repository port for BioPay draft POST /instrument-query stubs.
 */
public interface BioPayInstrumentQueryRepositoryPort {

    record IdempotencyRecord(String idempotencyKey, String fingerprint, BioPayInstrumentQueryResult result) {}

    Optional<IdempotencyRecord> findByIdempotencyKey(String idempotencyKey);

    void saveIdempotency(IdempotencyRecord record);

    int countQueries();
}
