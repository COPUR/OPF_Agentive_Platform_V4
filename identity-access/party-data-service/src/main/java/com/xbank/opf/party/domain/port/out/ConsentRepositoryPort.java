package com.xbank.opf.party.domain.port.out;

import com.xbank.opf.party.domain.model.Consent;
import java.util.Optional;

public interface ConsentRepositoryPort {
    Consent save(Consent consent);

    Optional<Consent> findById(String consentId);
}
