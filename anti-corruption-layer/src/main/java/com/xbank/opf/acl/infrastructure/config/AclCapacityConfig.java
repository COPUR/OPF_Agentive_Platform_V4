package com.xbank.opf.acl.infrastructure.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.concurrent.Semaphore;

@Configuration
public class AclCapacityConfig {

    @Bean(name = "aclProviderBulkhead")
    public Semaphore aclProviderBulkhead(
            @Value("${opf.acl.capacity.bulkhead-max-concurrent-calls:32}") int maxConcurrentCalls
    ) {
        if (maxConcurrentCalls < 1) {
            throw new IllegalArgumentException("opf.acl.capacity.bulkhead-max-concurrent-calls must be >= 1");
        }
        return new Semaphore(maxConcurrentCalls);
    }
}
