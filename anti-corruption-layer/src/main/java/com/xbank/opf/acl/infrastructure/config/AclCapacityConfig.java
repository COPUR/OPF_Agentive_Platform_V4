package com.xbank.opf.acl.infrastructure.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.concurrent.Semaphore;

@Configuration
public class AclCapacityConfig {

    @Bean
    public AclResilienceProperties aclResilienceProperties(AclModuleProperties properties) {
        return properties.toResilienceProperties();
    }

    @Bean(name = "aclProviderBulkhead")
    public Semaphore aclProviderBulkhead(AclModuleProperties properties) {
        return aclProviderBulkhead(properties.getCapacity().getBulkheadMaxConcurrentCalls());
    }

    public Semaphore aclProviderBulkhead(int maxConcurrentCalls) {
        if (maxConcurrentCalls < 1) {
            throw new IllegalArgumentException("opf.acl.capacity.bulkhead-max-concurrent-calls must be >= 1");
        }
        return new Semaphore(maxConcurrentCalls);
    }
}
