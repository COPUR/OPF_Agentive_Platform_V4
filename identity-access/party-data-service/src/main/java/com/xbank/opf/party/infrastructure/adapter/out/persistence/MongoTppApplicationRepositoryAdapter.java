package com.xbank.opf.party.infrastructure.adapter.out.persistence;

import com.xbank.opf.party.domain.model.TppApplication;
import com.xbank.opf.party.domain.port.out.TppApplicationRepositoryPort;
import java.util.Optional;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Repository;

@Repository
@ConditionalOnProperty(name = "opf.persistence.mode", havingValue = "mongodb")
public class MongoTppApplicationRepositoryAdapter implements TppApplicationRepositoryPort {

    private final TppApplicationMongoRepository mongoRepository;

    public MongoTppApplicationRepositoryAdapter(TppApplicationMongoRepository mongoRepository) {
        this.mongoRepository = mongoRepository;
    }

    @Override
    public TppApplication save(TppApplication application) {
        TppApplicationDocument saved = mongoRepository.save(TppApplicationDocument.fromDomain(application));
        return saved.toDomain();
    }

    @Override
    public Optional<TppApplication> findById(String applicationId) {
        return mongoRepository.findById(applicationId).map(TppApplicationDocument::toDomain);
    }
}
