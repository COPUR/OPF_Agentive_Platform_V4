package com.xbank.opf.cognitive;

import com.xbank.opf.cognitive.adapter.in.web.KubernetesHealthProbesController;
import com.xbank.opf.cognitive.infrastructure.config.CognitiveCapacityConfig;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.config.YamlPropertiesFactoryBean;
import org.springframework.core.io.ClassPathResource;

import java.util.Properties;
import java.util.concurrent.ExecutorService;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CognitiveCapacityConfigTest {

    @Test
    void loadsTwelveFactorGracefulShutdownAndBoundedPools() {
        YamlPropertiesFactoryBean yaml = new YamlPropertiesFactoryBean();
        yaml.setResources(new ClassPathResource("application.yml"));
        Properties props = yaml.getObject();
        assertNotNull(props);

        assertEquals("cognitive-layer", props.getProperty("spring.application.name"));
        assertEquals("true", props.getProperty("spring.threads.virtual.enabled"));
        assertEquals("graceful", props.getProperty("server.shutdown"));
        assertEquals("${SHUTDOWN_TIMEOUT:30s}", props.getProperty("spring.lifecycle.timeout-per-shutdown-phase"));
        assertEquals("true", props.getProperty("management.endpoint.health.probes.enabled"));
        assertTrue(props.getProperty("opf.temporal.target", "").contains("${TEMPORAL_TARGET:"));
        assertEquals("${MAX_WORKFLOW_THREADS:200}", props.getProperty("opf.cognitive.capacity.max-workflow-threads"));

        CognitiveCapacityConfig config = new CognitiveCapacityConfig();
        ExecutorService executor = config.cognitiveWorkflowExecutor(16);
        assertNotNull(executor);
        executor.shutdown();
        assertThrows(IllegalArgumentException.class, () -> config.cognitiveWorkflowExecutor(0));

        KubernetesHealthProbesController probes = new KubernetesHealthProbesController("cognitive-layer");
        assertEquals("UP", probes.health().get("status"));
        assertEquals("liveness", probes.liveness().get("probe"));
        assertEquals("readiness", probes.readiness().get("probe"));
    }
}
