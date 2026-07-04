package com.xbank.opf.patterns.fte;

import com.xbank.opf.patterns.fte.config.FteProperties;
import com.xbank.opf.patterns.harness.AgentFteData;
import com.xbank.opf.patterns.harness.MemoryBank;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;

@Component
public class FteOnboardingService implements ApplicationRunner {

    private final MemoryBank memoryBank;
    private final FteProperties properties;

    public FteOnboardingService(MemoryBank memoryBank, FteProperties properties) {
        this.memoryBank = memoryBank;
        this.properties = properties;
    }

    @Override
    public void run(ApplicationArguments args) {
        for (AgentFteCatalog.AgentFteDefinition definition : AgentFteCatalog.definitions()) {
            onboardFteIfNotExists(definition);
        }
    }

    private void onboardFteIfNotExists(AgentFteCatalog.AgentFteDefinition definition) {
        AgentFteRole role = definition.role();
        String sessionId = getSessionIdForRole(role);
        AgentFteData existingData = memoryBank.getFteData(sessionId);

        // Provision if missing or newly initialized
        if (existingData == null || existingData.getRole() == null) {
            AgentFteData newData = new AgentFteData(role, definition.displayName());
            newData.updateSkill(definition.defaultSkill(), definition.defaultSkillLevel());
            
            BigDecimal initialBudget = properties.getEconomics() != null && properties.getEconomics().getInitialBudget() != null 
                    ? properties.getEconomics().getInitialBudget() 
                    : new BigDecimal("100.00");
                    
            newData.getEconomicsProfile().setCurrentBudget(initialBudget);

            memoryBank.updateFteData(sessionId, newData);
            System.out.println("Onboarded FTE: " + definition.displayName() + " [" + sessionId + "] with " + initialBudget + " AI Credits");
        }
    }

    public static String getSessionIdForRole(AgentFteRole role) {
        return "fte-session-" + role.name().toLowerCase().replace("_", "-");
    }
}
