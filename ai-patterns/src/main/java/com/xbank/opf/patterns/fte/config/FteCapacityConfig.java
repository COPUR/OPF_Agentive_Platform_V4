package com.xbank.opf.patterns.fte.config;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.concurrent.Semaphore;

@Configuration
@EnableConfigurationProperties(AiPatternsModuleProperties.class)
public class FteCapacityConfig {

    @Bean(name = "fteProperties")
    public FteProperties fteProperties(AiPatternsModuleProperties properties) {
        return properties.getFte();
    }

    @Bean(name = "fteTemporalActivityBulkhead")
    public Semaphore fteTemporalActivityBulkhead(AiPatternsModuleProperties properties) {
        return fteTemporalActivityBulkhead(properties.getFte().getCapacity().getTemporalMaxConcurrentActivities());
    }

    public Semaphore fteTemporalActivityBulkhead(int maxConcurrentActivities) {
        if (maxConcurrentActivities < 1) {
            throw new IllegalArgumentException("opf.fte.capacity.temporal-max-concurrent-activities must be >= 1");
        }
        return new Semaphore(maxConcurrentActivities);
    }
}
