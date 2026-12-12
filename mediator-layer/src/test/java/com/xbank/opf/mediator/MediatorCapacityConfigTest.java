package com.xbank.opf.mediator;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.config.YamlPropertiesFactoryBean;
import org.springframework.core.io.ClassPathResource;

import java.util.Properties;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

class MediatorCapacityConfigTest {

    @Test
    void loadsTwelveFactorGracefulShutdownKafkaAndHikariBounds() {
        YamlPropertiesFactoryBean yaml = new YamlPropertiesFactoryBean();
        yaml.setResources(new ClassPathResource("application.yml"));
        Properties props = yaml.getObject();
        assertNotNull(props);

        assertEquals("mediator-layer", props.getProperty("spring.application.name"));
        assertEquals("true", props.getProperty("spring.threads.virtual.enabled"));
        assertEquals("graceful", props.getProperty("server.shutdown"));
        assertEquals("${SHUTDOWN_TIMEOUT:30s}", props.getProperty("spring.lifecycle.timeout-per-shutdown-phase"));
        assertEquals("${KAFKA_LISTENER_CONCURRENCY:3}", props.getProperty("spring.kafka.listener.concurrency"));
        assertEquals("${HIKARI_MAX_POOL_SIZE:20}", props.getProperty("spring.datasource.hikari.maximum-pool-size"));
        assertEquals("${OUTBOX_WORKERS:8}", props.getProperty("opf.mediator.capacity.outbox-workers"));
    }
}
