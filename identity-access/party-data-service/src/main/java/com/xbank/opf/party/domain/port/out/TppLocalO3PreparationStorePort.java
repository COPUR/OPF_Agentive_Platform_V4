package com.xbank.opf.party.domain.port.out;

import com.xbank.opf.party.domain.model.TppLocalO3Artifacts;
import java.util.List;
import java.util.Optional;

/**
 * Outbound persistence port for bounded idempotent TPP local O3 preparation bundles (OPF-142).
 */
public interface TppLocalO3PreparationStorePort {

    Optional<TppLocalO3Artifacts> findByIdempotencyKey(String idempotencyKey);

    TppLocalO3Artifacts save(TppLocalO3Artifacts artifacts);

    List<TppLocalO3Artifacts> findAll(int limit);

    int count();
}
