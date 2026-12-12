package com.xbank.opf.patterns.fte.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.concurrent.Semaphore;

@Configuration
public class FteCapacityConfig {

    @Bean(name = "fteTemporalActivityBulkhead")
    public Semaphore fteTemporalActivityBulkhead(
            @Value("${opf.fte.capacity.temporal-max-concurrent-activities:10}") int maxConcurrentActivities
    ) {
        if (maxConcurrentActivities < 1) {
            throw new IllegalArgumentException("opf.fte.capacity.temporal-max-concurrent-activities must be >= 1");
        }
        return new Semaphore(maxConcurrentActivities);
    }
}
