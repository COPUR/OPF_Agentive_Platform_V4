package com.xbank.opf.mediator.infrastructure.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

@Configuration
public class MediatorCapacityConfig {

    @Bean(name = "mediatorOutboxExecutor", destroyMethod = "shutdown")
    public ExecutorService mediatorOutboxExecutor(
            @Value("${opf.mediator.capacity.outbox-workers:8}") int outboxWorkers
    ) {
        if (outboxWorkers < 1) {
            throw new IllegalArgumentException("opf.mediator.capacity.outbox-workers must be >= 1");
        }
        return Executors.newFixedThreadPool(outboxWorkers);
    }
}
