package com.xbank.opf.mediator.infrastructure.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

@Configuration
public class MediatorCapacityConfig {

    @Bean(name = "mediatorOutboxExecutor", destroyMethod = "shutdown")
    public ExecutorService mediatorOutboxExecutor(MediatorModuleProperties properties) {
        return mediatorOutboxExecutor(properties.getCapacity().getOutboxWorkers());
    }

    public ExecutorService mediatorOutboxExecutor(int outboxWorkers) {
        if (outboxWorkers < 1) {
            throw new IllegalArgumentException("opf.mediator.capacity.outbox-workers must be >= 1");
        }
        return Executors.newFixedThreadPool(outboxWorkers);
    }
}
