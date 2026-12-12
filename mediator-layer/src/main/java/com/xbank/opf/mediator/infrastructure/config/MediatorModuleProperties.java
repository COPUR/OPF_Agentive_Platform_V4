package com.xbank.opf.mediator.infrastructure.config;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * Single validated configuration loader for the mediator-layer module.
 */
@Validated
@ConfigurationProperties(prefix = "opf.mediator")
public class MediatorModuleProperties {

    @NotNull
    @Valid
    private final Capacity capacity = new Capacity();

    @NotNull
    @Valid
    private final Persistence persistence = new Persistence();

    public Capacity getCapacity() {
        return capacity;
    }

    public Persistence getPersistence() {
        return persistence;
    }

    public static class Capacity {
        @Min(1)
        private int outboxWorkers = 8;

        public int getOutboxWorkers() {
            return outboxWorkers;
        }

        public void setOutboxWorkers(int outboxWorkers) {
            this.outboxWorkers = outboxWorkers;
        }
    }

    public static class Persistence {
        @NotNull
        @Pattern(regexp = "memory|jpa", message = "opf.mediator.persistence.mode must be 'memory' or 'jpa'")
        private String mode = "memory";

        public String getMode() {
            return mode;
        }

        public void setMode(String mode) {
            this.mode = mode;
        }
    }
}
