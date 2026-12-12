package com.xbank.opf.patterns.fte.config;

import com.xbank.opf.patterns.fte.AgentFteRole;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;
import java.util.Map;

public class FteProperties {

    @NotNull
    @Valid
    private final Capacity capacity = new Capacity();

    @NotNull
    @Valid
    private final Economics economics = new Economics();

    @NotNull
    @Valid
    private final Kafka kafka = new Kafka();

    private Map<AgentFteRole, String> prompts;

    public Capacity getCapacity() {
        return capacity;
    }

    public Economics getEconomics() {
        return economics;
    }

    public Kafka getKafka() {
        return kafka;
    }

    public Map<AgentFteRole, String> getPrompts() {
        return prompts;
    }

    public void setPrompts(Map<AgentFteRole, String> prompts) {
        this.prompts = prompts;
    }

    public static class Capacity {
        @Min(1)
        private int websocketMaxConcurrentTasks = 16;

        @Min(1)
        private int temporalMaxConcurrentActivities = 10;

        public int getWebsocketMaxConcurrentTasks() {
            return websocketMaxConcurrentTasks;
        }

        public void setWebsocketMaxConcurrentTasks(int websocketMaxConcurrentTasks) {
            this.websocketMaxConcurrentTasks = websocketMaxConcurrentTasks;
        }

        public int getTemporalMaxConcurrentActivities() {
            return temporalMaxConcurrentActivities;
        }

        public void setTemporalMaxConcurrentActivities(int temporalMaxConcurrentActivities) {
            this.temporalMaxConcurrentActivities = temporalMaxConcurrentActivities;
        }
    }

    public static class Economics {
        @DecimalMin("0.0")
        private BigDecimal initialBudget;

        @DecimalMin("0.0")
        private BigDecimal costLow;

        @DecimalMin("0.0")
        private BigDecimal costMedium;

        @DecimalMin("0.0")
        private BigDecimal costHigh;

        public BigDecimal getInitialBudget() {
            return initialBudget;
        }

        public void setInitialBudget(BigDecimal initialBudget) {
            this.initialBudget = initialBudget;
        }

        public BigDecimal getCostLow() {
            return costLow;
        }

        public void setCostLow(BigDecimal costLow) {
            this.costLow = costLow;
        }

        public BigDecimal getCostMedium() {
            return costMedium;
        }

        public void setCostMedium(BigDecimal costMedium) {
            this.costMedium = costMedium;
        }

        public BigDecimal getCostHigh() {
            return costHigh;
        }

        public void setCostHigh(BigDecimal costHigh) {
            this.costHigh = costHigh;
        }
    }

    public static class Kafka {
        @NotBlank
        private String executeTopic = "fte.task.execute";

        @NotBlank
        private String resultTopic = "fte.task.result";

        @NotBlank
        private String groupId = "agent-fte-group";

        public String getExecuteTopic() {
            return executeTopic;
        }

        public void setExecuteTopic(String executeTopic) {
            this.executeTopic = executeTopic;
        }

        public String getResultTopic() {
            return resultTopic;
        }

        public void setResultTopic(String resultTopic) {
            this.resultTopic = resultTopic;
        }

        public String getGroupId() {
            return groupId;
        }

        public void setGroupId(String groupId) {
            this.groupId = groupId;
        }
    }
}
