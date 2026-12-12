package com.xbank.opf.cognitive.infrastructure.config;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * Single validated configuration loader for the cognitive-layer module.
 */
@Validated
@ConfigurationProperties(prefix = "opf")
public class CognitiveModuleProperties {

    @NotNull
    @Valid
    private final Cognitive cognitive = new Cognitive();

    @NotNull
    @Valid
    private final Temporal temporal = new Temporal();

    public Cognitive getCognitive() {
        return cognitive;
    }

    public Temporal getTemporal() {
        return temporal;
    }

    public static class Cognitive {
        @NotNull
        @Valid
        private final Capacity capacity = new Capacity();

        public Capacity getCapacity() {
            return capacity;
        }
    }

    public static class Capacity {
        @Min(1)
        private int maxWorkflowThreads = 200;

        public int getMaxWorkflowThreads() {
            return maxWorkflowThreads;
        }

        public void setMaxWorkflowThreads(int maxWorkflowThreads) {
            this.maxWorkflowThreads = maxWorkflowThreads;
        }
    }

    public static class Temporal {
        @NotBlank
        private String target = "127.0.0.1:7233";

        @NotNull
        @Valid
        private final TaskQueues taskQueues = new TaskQueues();

        public String getTarget() {
            return target;
        }

        public void setTarget(String target) {
            this.target = target;
        }

        public TaskQueues getTaskQueues() {
            return taskQueues;
        }
    }

    public static class TaskQueues {
        @NotBlank
        private String openFinance = "OPEN_FINANCE_QUEUE";

        public String getOpenFinance() {
            return openFinance;
        }

        public void setOpenFinance(String openFinance) {
            this.openFinance = openFinance;
        }
    }
}
