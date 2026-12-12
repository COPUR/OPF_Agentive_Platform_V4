package com.xbank.opf.party.infrastructure.config;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.config.YamlPropertiesFactoryBean;
import org.springframework.core.io.ClassPathResource;

import java.util.Properties;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PartyCapacityConfigTest {

    @Test
    void loadsTwelveFactorGracefulShutdownAndMongoPoolBounds() {
        YamlPropertiesFactoryBean yaml = new YamlPropertiesFactoryBean();
        yaml.setResources(new ClassPathResource("application.yml"));
        Properties props = yaml.getObject();
        assertNotNull(props);

        assertEquals("party-data-service", props.getProperty("spring.application.name"));
        assertEquals("true", props.getProperty("spring.threads.virtual.enabled"));
        assertEquals("graceful", props.getProperty("server.shutdown"));
        assertTrue(props.getProperty("spring.data.mongodb.uri", "").contains("${MONGODB_URI:"));
        assertEquals("${MONGO_MAX_POOL_SIZE:40}", props.getProperty("opf.party.capacity.mongo-max-pool-size"));
        assertEquals("true", props.getProperty("management.endpoint.health.probes.enabled"));
    }
}
