package com.xbank.opf.patterns.fte.economics;

import com.xbank.opf.patterns.fte.AgentFteRole;
import com.xbank.opf.patterns.fte.FteOnboardingService;
import com.xbank.opf.patterns.fte.config.FteProperties;
import com.xbank.opf.patterns.harness.AgentFteData;
import com.xbank.opf.patterns.harness.AiMessage;
import com.xbank.opf.patterns.harness.MemoryBank;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FteCostOptimizerConcurrencyTest {

    @Test
    void concurrentRequestsOnSameRoleCannotOverspendBudget() throws Exception {
        ConcurrentMemoryBank memoryBank = new ConcurrentMemoryBank();
        FteProperties properties = new FteProperties();
        properties.getEconomics().setCostLow(new BigDecimal("0.05"));
        properties.getEconomics().setCostMedium(new BigDecimal("0.50"));
        properties.getEconomics().setCostHigh(new BigDecimal("2.00"));
        FteCostOptimizer optimizer = new FteCostOptimizer(memoryBank, properties);

        AgentFteRole role = AgentFteRole.TOPOLOGY_SYNTHESIS;
        String sessionId = FteOnboardingService.getSessionIdForRole(role);
        AgentFteData data = new AgentFteData(role, "Concurrent Agent");
        data.getEconomicsProfile().setCurrentBudget(new BigDecimal("5.00"));
        memoryBank.updateFteData(sessionId, data);

        int totalRequests = 30;
        String mediumPrompt = "M".repeat(300); // 0.50 each -> exactly 10 can succeed

        ExecutorService pool = Executors.newFixedThreadPool(totalRequests);
        CountDownLatch ready = new CountDownLatch(totalRequests);
        CountDownLatch start = new CountDownLatch(1);
        AtomicInteger successes = new AtomicInteger(0);
        AtomicInteger budgetFailures = new AtomicInteger(0);

        List<Future<?>> futures = new ArrayList<>();
        for (int i = 0; i < totalRequests; i++) {
            futures.add(pool.submit(() -> {
                ready.countDown();
                try {
                    start.await(5, TimeUnit.SECONDS);
                    optimizer.authorizeAndConsume(role, mediumPrompt);
                    successes.incrementAndGet();
                } catch (InsufficientFteBudgetException expected) {
                    budgetFailures.incrementAndGet();
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                }
            }));
        }

        assertTrue(ready.await(5, TimeUnit.SECONDS));
        start.countDown();
        for (Future<?> future : futures) {
            future.get(10, TimeUnit.SECONDS);
        }
        pool.shutdownNow();

        assertEquals(10, successes.get());
        assertEquals(20, budgetFailures.get());
        AgentFteData finalData = memoryBank.getFteData(sessionId);
        assertEquals(0, finalData.getEconomicsProfile().getCurrentBudget().compareTo(BigDecimal.ZERO));
        assertEquals(0, finalData.getEconomicsProfile().getLifetimeConsumption().compareTo(new BigDecimal("5.00")));
    }

    @Test
    void concurrentRequestsAcrossDistinctRolesMaintainIndependentAccurateBudgets() throws Exception {
        ConcurrentMemoryBank memoryBank = new ConcurrentMemoryBank();
        FteProperties properties = new FteProperties();
        properties.getEconomics().setCostLow(new BigDecimal("0.10"));
        FteCostOptimizer optimizer = new FteCostOptimizer(memoryBank, properties);

        AgentFteRole roleA = AgentFteRole.TOPOLOGY_SYNTHESIS;
        AgentFteRole roleB = AgentFteRole.COMPLIANCE_VALIDATION;

        for (AgentFteRole role : List.of(roleA, roleB)) {
            AgentFteData data = new AgentFteData(role, role.name());
            data.getEconomicsProfile().setCurrentBudget(new BigDecimal("1.00"));
            memoryBank.updateFteData(FteOnboardingService.getSessionIdForRole(role), data);
        }

        ExecutorService pool = Executors.newFixedThreadPool(8);
        List<Future<?>> futures = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            futures.add(pool.submit(() -> optimizer.authorizeAndConsume(roleA, "short")));
            futures.add(pool.submit(() -> optimizer.authorizeAndConsume(roleB, "short")));
        }
        for (Future<?> future : futures) {
            future.get(10, TimeUnit.SECONDS);
        }
        pool.shutdownNow();

        for (AgentFteRole role : List.of(roleA, roleB)) {
            AgentFteData updated = memoryBank.getFteData(FteOnboardingService.getSessionIdForRole(role));
            assertEquals(0, updated.getEconomicsProfile().getCurrentBudget().compareTo(BigDecimal.ZERO));
            assertEquals(0, updated.getEconomicsProfile().getLifetimeConsumption().compareTo(new BigDecimal("1.00")));
        }
    }

    private static final class ConcurrentMemoryBank implements MemoryBank {
        private final ConcurrentHashMap<String, AgentFteData> storage = new ConcurrentHashMap<>();

        @Override
        public List<AiMessage> getHistory(String sessionId) {
            return List.of();
        }

        @Override
        public void saveMessage(String sessionId, AiMessage message) {
        }

        @Override
        public AgentFteData getFteData(String sessionId) {
            return storage.get(sessionId);
        }

        @Override
        public void updateFteData(String sessionId, AgentFteData data) {
            storage.put(sessionId, data);
        }
    }
}
