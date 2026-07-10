package com.xbank.opf.acl.infrastructure.config;

import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

class AclResiliencePropertiesTest {

    @Test
    void appliesTwelveFactorDefaultsWhenEnvironmentOmitsOptionalValues() {
        AclResilienceProperties properties = new AclResilienceProperties(false, null, null);

        assertFalse(properties.silverCopyFallbackEnabled());
        assertEquals(Duration.ofMinutes(5), properties.silverCopyMaxAge());
        assertEquals(Duration.ofSeconds(2), properties.providerTimeout());
    }
}
