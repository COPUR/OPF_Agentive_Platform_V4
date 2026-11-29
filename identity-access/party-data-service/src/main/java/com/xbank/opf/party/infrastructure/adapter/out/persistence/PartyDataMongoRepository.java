package com.xbank.opf.party.infrastructure.adapter.out.persistence;

import java.util.Optional;
import org.springframework.data.mongodb.repository.MongoRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface PartyDataMongoRepository extends MongoRepository<PartyProfileDocument, String> {
    Optional<PartyProfileDocument> findByNationalId(String nationalId);
}
