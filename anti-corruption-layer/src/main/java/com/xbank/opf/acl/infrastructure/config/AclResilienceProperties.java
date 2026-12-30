package com.xbank.opf.acl.infrastructure.config;

import java.time.Duration;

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
