package com.xbank.opf.party.infrastructure.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.mongodb.autoconfigure.MongoClientSettingsBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class PartyCapacityConfig {

    @Bean
    public MongoClientSettingsBuilderCustomizer partyMongoCapacityCustomizer(
            @Value("${opf.party.capacity.mongo-max-pool-size:40}") int mongoMaxPoolSize
    ) {
        if (mongoMaxPoolSize < 1) {
            throw new IllegalArgumentException("opf.party.capacity.mongo-max-pool-size must be >= 1");
        }
        return builder -> builder.applyToConnectionPoolSettings(pool -> pool.maxSize(mongoMaxPoolSize));
    }
}
