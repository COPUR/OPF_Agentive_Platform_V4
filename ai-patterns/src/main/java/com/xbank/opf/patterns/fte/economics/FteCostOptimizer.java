package com.xbank.opf.patterns.fte.economics;

import com.xbank.opf.patterns.fte.AgentFteRole;
import com.xbank.opf.patterns.fte.FteOnboardingService;
import com.xbank.opf.patterns.fte.config.FteProperties;
import com.xbank.opf.patterns.harness.AgentFteData;
import com.xbank.opf.patterns.harness.MemoryBank;
import com.xbank.opf.patterns.harness.ModelTokenUsage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.locks.ReentrantLock;

@Service
public class FteCostOptimizer {

    private static final Logger log = LoggerFactory.getLogger(FteCostOptimizer.class);

    private final MemoryBank memoryBank;
    private final FteProperties properties;
    private final ConcurrentHashMap<AgentFteRole, ReentrantLock> roleLocks = new ConcurrentHashMap<>();

    public FteCostOptimizer(MemoryBank memoryBank, FteProperties properties) {
        this.memoryBank = memoryBank;
        this.properties = properties;
    }

    /**
     * Atomically authorizes and consumes the estimated AI credits required to perform the task.
     * Per-role locking prevents concurrent requests from overspending an Agent-FTE's budget.
     *
     * @param role The Agent-FTE performing the task.
     * @param prompt The task prompt.
     */
    public void authorizeAndConsume(AgentFteRole role, String prompt) {
        if (role == null) {
            throw new IllegalArgumentException("AgentFteRole is required");
        }
        ReentrantLock roleLock = roleLocks.computeIfAbsent(role, ignored -> new ReentrantLock());
        roleLock.lock();
        try {
            String sessionId = FteOnboardingService.getSessionIdForRole(role);
            AgentFteData fteData = memoryBank.getFteData(sessionId);

            if (fteData == null) {
                throw new IllegalStateException("Agent FTE profile not found in memory bank for role: " + role);
            }

            FteEconomicsProfile economy = fteData.getEconomicsProfile();
            FteTaskComplexity inferredComplexity = FteTaskComplexity.inferFromPrompt(prompt);
            BigDecimal requiredCost = getCostForComplexity(inferredComplexity);

            if (economy.getCurrentBudget().compareTo(requiredCost) < 0) {
                throw new InsufficientFteBudgetException(role, economy.getCurrentBudget(), requiredCost);
            }

            economy.consume(requiredCost);
            memoryBank.updateFteData(sessionId, fteData);

            log.info(
                    "fte_cost_authorized role={} complexity={} requiredCost={} remainingBudget={}",
                    role,
                    inferredComplexity,
                    requiredCost,
                    economy.getCurrentBudget()
            );
        } finally {
            roleLock.unlock();
        }
    }

    public void recordObservedTokenUsage(AgentFteRole role, ModelTokenUsage usage) {
        if (role == null) {
            throw new IllegalArgumentException("AgentFteRole is required");
        }
        if (usage == null) {
            throw new IllegalArgumentException("ModelTokenUsage is required");
        }
        ReentrantLock roleLock = roleLocks.computeIfAbsent(role, ignored -> new ReentrantLock());
        roleLock.lock();
        try {
            String sessionId = FteOnboardingService.getSessionIdForRole(role);
            AgentFteData fteData = memoryBank.getFteData(sessionId);
            if (fteData == null) {
                throw new IllegalStateException("Agent FTE profile not found in memory bank for role: " + role);
            }
            fteData.getEconomicsProfile().recordTokens(usage.promptTokens(), usage.completionTokens());
            memoryBank.updateFteData(sessionId, fteData);
            log.info(
                    "fte_tokens_recorded role={} promptTokens={} completionTokens={} totalObservedPrompt={} totalObservedCompletion={}",
                    role,
                    usage.promptTokens(),
                    usage.completionTokens(),
                    fteData.getEconomicsProfile().getObservedPromptTokens(),
                    fteData.getEconomicsProfile().getObservedCompletionTokens()
            );
        } finally {
            roleLock.unlock();
        }
    }

    private BigDecimal getCostForComplexity(FteTaskComplexity complexity) {
        return switch (complexity) {
            case LOW -> properties.getEconomics().getCostLow();
            case MEDIUM -> properties.getEconomics().getCostMedium();
            case HIGH -> properties.getEconomics().getCostHigh();
        };
    }
}
