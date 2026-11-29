package com.xbank.opf.party.infrastructure.adapter.out.persistence;

import com.xbank.opf.party.domain.model.Consent;
import com.xbank.opf.party.domain.port.out.ConsentRepositoryPort;
import java.util.Optional;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Repository;

@Repository
@ConditionalOnProperty(name = "opf.persistence.mode", havingValue = "mongodb")
public class MongoConsentRepositoryAdapter implements ConsentRepositoryPort {

    private final ConsentMongoRepository mongoRepository;

    public MongoConsentRepositoryAdapter(ConsentMongoRepository mongoRepository) {
        this.mongoRepository = mongoRepository;
    }

    @Override
    public Consent save(Consent consent) {
        ConsentDocument saved = mongoRepository.save(ConsentDocument.fromDomain(consent));
        return saved.toDomain();
    }

    @Override
    public Optional<Consent> findById(String consentId) {
        return mongoRepository.findById(consentId).map(ConsentDocument::toDomain);
    }
}
