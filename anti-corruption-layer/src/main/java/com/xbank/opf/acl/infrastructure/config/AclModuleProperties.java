package com.xbank.opf.acl.infrastructure.config;

import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.time.Duration;

/**
 * Single validated configuration loader for the anti-corruption-layer module.
 */
@Validated
@ConfigurationProperties(prefix = "opf.acl")
public class AclModuleProperties {

    @NotNull
    @Valid
    private final Resilience resilience = new Resilience();

    @NotNull
    @Valid
    private final Capacity capacity = new Capacity();

    public Resilience getResilience() {
        return resilience;
    }

    public Capacity getCapacity() {
        return capacity;
    }

    public AclResilienceProperties toResilienceProperties() {
        return new AclResilienceProperties(
                resilience.isSilverCopyFallbackEnabled(),
                resilience.getSilverCopyMaxAge(),
                resilience.getProviderTimeout()
        );
    }

    public static class Resilience {
        private boolean silverCopyFallbackEnabled = false;

        @NotNull
        private Duration silverCopyMaxAge = Duration.ofMinutes(5);

        @NotNull
        private Duration providerTimeout = Duration.ofSeconds(2);

        public boolean isSilverCopyFallbackEnabled() {
            return silverCopyFallbackEnabled;
        }

        public void setSilverCopyFallbackEnabled(boolean silverCopyFallbackEnabled) {
            this.silverCopyFallbackEnabled = silverCopyFallbackEnabled;
        }

        public Duration getSilverCopyMaxAge() {
            return silverCopyMaxAge;
        }

        public void setSilverCopyMaxAge(Duration silverCopyMaxAge) {
            this.silverCopyMaxAge = silverCopyMaxAge;
        }

        public Duration getProviderTimeout() {
            return providerTimeout;
        }

        public void setProviderTimeout(Duration providerTimeout) {
            this.providerTimeout = providerTimeout;
        }

        @AssertTrue(message = "opf.acl.resilience.silver-copy-max-age must be positive")
        public boolean isSilverCopyMaxAgePositive() {
            return silverCopyMaxAge != null && !silverCopyMaxAge.isNegative() && !silverCopyMaxAge.isZero();
        }

        @AssertTrue(message = "opf.acl.resilience.provider-timeout must be positive")
        public boolean isProviderTimeoutPositive() {
            return providerTimeout != null && !providerTimeout.isNegative() && !providerTimeout.isZero();
        }
    }

    public static class Capacity {
        @Min(1)
        private int bulkheadMaxConcurrentCalls = 32;

        public int getBulkheadMaxConcurrentCalls() {
            return bulkheadMaxConcurrentCalls;
        }

        public void setBulkheadMaxConcurrentCalls(int bulkheadMaxConcurrentCalls) {
            this.bulkheadMaxConcurrentCalls = bulkheadMaxConcurrentCalls;
        }
    }
}
