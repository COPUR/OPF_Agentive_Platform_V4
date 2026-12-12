package com.xbank.opf.patterns.fte.economics;

import java.math.BigDecimal;

public class FteEconomicsProfile {
    
    private BigDecimal currentBudget;
    private BigDecimal lifetimeConsumption;
    private long observedPromptTokens;
    private long observedCompletionTokens;

    public FteEconomicsProfile() {
        this.currentBudget = BigDecimal.ZERO;
        this.lifetimeConsumption = BigDecimal.ZERO;
    }

    public FteEconomicsProfile(BigDecimal initialBudget) {
        this.currentBudget = initialBudget;
        this.lifetimeConsumption = BigDecimal.ZERO;
    }

    public BigDecimal getCurrentBudget() {
        return currentBudget;
    }

    public void setCurrentBudget(BigDecimal currentBudget) {
        this.currentBudget = currentBudget;
    }

    public BigDecimal getLifetimeConsumption() {
        return lifetimeConsumption;
    }

    public void setLifetimeConsumption(BigDecimal lifetimeConsumption) {
        this.lifetimeConsumption = lifetimeConsumption;
    }

    public void consume(BigDecimal cost) {
        this.currentBudget = this.currentBudget.subtract(cost);
        this.lifetimeConsumption = this.lifetimeConsumption.add(cost);
    }

    public long getObservedPromptTokens() {
        return observedPromptTokens;
    }

    public void setObservedPromptTokens(long observedPromptTokens) {
        this.observedPromptTokens = observedPromptTokens;
    }

    public long getObservedCompletionTokens() {
        return observedCompletionTokens;
    }

    public void setObservedCompletionTokens(long observedCompletionTokens) {
        this.observedCompletionTokens = observedCompletionTokens;
    }

    public void recordTokens(long promptTokens, long completionTokens) {
        if (promptTokens < 0 || completionTokens < 0) {
            throw new IllegalArgumentException("Observed token counts cannot be negative");
        }
        this.observedPromptTokens += promptTokens;
        this.observedCompletionTokens += completionTokens;
    }
}
