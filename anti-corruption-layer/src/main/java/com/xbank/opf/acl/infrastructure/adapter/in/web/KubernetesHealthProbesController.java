package com.xbank.opf.acl.infrastructure.adapter.in.web;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@ConditionalOnProperty(name = "management.endpoint.health.probes.enabled", havingValue = "true")
public class KubernetesHealthProbesController {

    private final String serviceName;

    public KubernetesHealthProbesController(@Value("${spring.application.name:anti-corruption-layer}") String serviceName) {
        this.serviceName = serviceName;
    }

    @GetMapping("/actuator/health")
    public Map<String, Object> health() {
        return Map.of("status", "UP", "service", serviceName);
    }

    @GetMapping("/actuator/health/liveness")
    public Map<String, Object> liveness() {
        return Map.of("status", "UP", "probe", "liveness", "service", serviceName);
    }

    @GetMapping("/actuator/health/readiness")
    public Map<String, Object> readiness() {
        return Map.of("status", "UP", "probe", "readiness", "service", serviceName);
    }
}
