package com.xbank.opf.acl.infrastructure.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;

@Configuration
public class AclInfrastructureConfig {

    @Bean
    public Clock systemClock() {
        return Clock.systemUTC();
    }
}
