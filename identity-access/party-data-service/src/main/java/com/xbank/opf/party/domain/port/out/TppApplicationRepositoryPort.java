package com.xbank.opf.party.domain.port.out;

import com.xbank.opf.party.domain.model.TppApplication;
import java.util.Optional;

public interface TppApplicationRepositoryPort {
    TppApplication save(TppApplication application);

    Optional<TppApplication> findById(String applicationId);
}
