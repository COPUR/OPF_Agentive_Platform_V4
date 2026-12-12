package com.xbank.opf.cognitive.infrastructure.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

@Configuration
public class CognitiveCapacityConfig {

    @Bean(name = "cognitiveWorkflowExecutor", destroyMethod = "shutdown")
    public ExecutorService cognitiveWorkflowExecutor(
            @Value("${opf.cognitive.capacity.max-workflow-threads:200}") int maxWorkflowThreads
    ) {
        if (maxWorkflowThreads < 1) {
            throw new IllegalArgumentException("opf.cognitive.capacity.max-workflow-threads must be >= 1");
        }
        return Executors.newFixedThreadPool(maxWorkflowThreads);
    }
}
