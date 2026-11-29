package com.xbank.opf.party.infrastructure.adapter.out.persistence;

import java.util.List;
import java.util.Optional;
import org.springframework.data.mongodb.repository.MongoRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface TppApplicationMongoRepository extends MongoRepository<TppApplicationDocument, String> {
    List<TppApplicationDocument> findByStatus(String status);

    Optional<TppApplicationDocument> findByClientId(String clientId);
}
