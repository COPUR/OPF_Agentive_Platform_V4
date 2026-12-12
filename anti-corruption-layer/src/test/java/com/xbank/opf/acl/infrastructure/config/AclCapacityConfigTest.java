package com.xbank.opf.acl.infrastructure.config;

import com.xbank.opf.acl.infrastructure.adapter.in.web.KubernetesHealthProbesController;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.config.YamlPropertiesFactoryBean;
import org.springframework.core.io.ClassPathResource;

import java.util.Properties;
import java.util.concurrent.Semaphore;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

class AclCapacityConfigTest {

    @Test
    void loadsTwelveFactorGracefulShutdownAndAclBulkheadBounds() {
        YamlPropertiesFactoryBean yaml = new YamlPropertiesFactoryBean();
        yaml.setResources(new ClassPathResource("application.yml"));
        Properties props = yaml.getObject();
        assertNotNull(props);

        assertEquals("anti-corruption-layer", props.getProperty("spring.application.name"));
        assertEquals("true", props.getProperty("spring.threads.virtual.enabled"));
        assertEquals("graceful", props.getProperty("server.shutdown"));
        assertEquals("${ACL_PROVIDER_TIMEOUT:2s}", props.getProperty("opf.acl.resilience.provider-timeout"));
        assertEquals("${ACL_BULKHEAD_MAX_CALLS:32}", props.getProperty("opf.acl.capacity.bulkhead-max-concurrent-calls"));
        assertEquals("true", props.getProperty("management.endpoint.health.probes.enabled"));

        AclCapacityConfig config = new AclCapacityConfig();
        Semaphore bulkhead = config.aclProviderBulkhead(32);
        assertEquals(32, bulkhead.availablePermits());
        assertThrows(IllegalArgumentException.class, () -> config.aclProviderBulkhead(0));

        KubernetesHealthProbesController probes = new KubernetesHealthProbesController("anti-corruption-layer");
        assertEquals("UP", probes.health().get("status"));
        assertEquals("liveness", probes.liveness().get("probe"));
        assertEquals("readiness", probes.readiness().get("probe"));
    }
}
