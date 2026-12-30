package com.xbank.opf.party.infrastructure.config;

import com.mongodb.MongoClientSettings;
import com.xbank.opf.party.application.port.in.EnforceConsentScopeUseCase;
import com.xbank.opf.party.infrastructure.adapter.in.web.KubernetesHealthProbesController;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryAispDataAdapter;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryConsentRepository;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryConsentScopeAuditAdapter;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryConsentScopeIdempotencyAdapter;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.config.YamlPropertiesFactoryBean;
import org.springframework.boot.mongodb.autoconfigure.MongoClientSettingsBuilderCustomizer;
import org.springframework.core.io.ClassPathResource;

import java.util.Properties;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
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
        assertTrue(props.getProperty("spring.mongodb.uri", "").contains("${MONGODB_URI:"));
        assertEquals("${MONGO_MAX_POOL_SIZE:40}", props.getProperty("opf.party.capacity.mongo-max-pool-size"));
        assertEquals("true", props.getProperty("management.endpoint.health.probes.enabled"));

        PartyCapacityConfig config = new PartyCapacityConfig();
        MongoClientSettingsBuilderCustomizer customizer = config.partyMongoCapacityCustomizer(25);
        MongoClientSettings.Builder builder = MongoClientSettings.builder();
        customizer.customize(builder);
        assertEquals(25, builder.build().getConnectionPoolSettings().getMaxSize());
        assertThrows(IllegalArgumentException.class, () -> config.partyMongoCapacityCustomizer(0));

        KubernetesHealthProbesController probes = new KubernetesHealthProbesController("party-data-service");
        assertEquals("UP", probes.health().get("status"));
        assertEquals("liveness", probes.liveness().get("probe"));
        assertEquals("readiness", probes.readiness().get("probe"));

        EnforceConsentScopeUseCase wiredUseCase = config.enforceConsentScopeUseCase(
                new InMemoryConsentRepository(),
                new InMemoryAispDataAdapter(),
                new InMemoryConsentScopeAuditAdapter(),
                new InMemoryConsentScopeIdempotencyAdapter()
        );
        assertNotNull(wiredUseCase);
        assertTrue(wiredUseCase.verifyAuditIntegrity());
    }
}
