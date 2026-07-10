package com.xbank.opf.acl.infrastructure.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

@ConfigurationProperties(prefix = "opf.acl.resilience")
public record AclResilienceProperties(
        boolean silverCopyFallbackEnabled,
        Duration silverCopyMaxAge,
        Duration providerTimeout
) {
    public AclResilienceProperties {
        silverCopyMaxAge = silverCopyMaxAge == null ? Duration.ofMinutes(5) : silverCopyMaxAge;
        providerTimeout = providerTimeout == null ? Duration.ofSeconds(2) : providerTimeout;
    }
}
