package com.xbank.opf.patterns.fte.workflow;

import com.xbank.opf.patterns.fte.AgentFteRole;
import com.xbank.opf.patterns.fte.FteHarnessCoordinator;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SdlcArchitectureActivitiesImplTest {

    @Test
    void routesEverySdlcActivityToTheExpectedAgentFteRole() {
        FakeHarnessCoordinator coordinator = new FakeHarnessCoordinator();
        SdlcArchitectureActivitiesImpl activities = new SdlcArchitectureActivitiesImpl(coordinator);

        activities.executeIngestion("jira-prd");
        activities.createTraceabilityRegister("ingested-context");
        activities.executeBusinessArchitecture("ingested-context");
        activities.executeTopology("business-architecture");
        activities.executeOpfMicroserviceArchitecture("topology");
        activities.executeDataArchitecture("microservice-design");
        activities.executeSreArchitecture("operational-context");
        activities.executeDevSecOps("release-context");
        activities.executeCompliance("lld-context");
        activities.createArchitectureDecisions("evidence-context");
        activities.createTddHexagonalImplementationPlan("design-context");
        activities.coordinateSlackCollaboration("collaboration-context");
        activities.requestHitlJiraApproval("approval-context");
        activities.publishConfluenceDocumentation("documentation-context");
        activities.updateDeploymentSkillsAndMemory("deployment-context");

        assertEquals(List.of(
                AgentFteRole.AUTONOMOUS_INGESTION,
                AgentFteRole.AUTONOMOUS_INGESTION,
                AgentFteRole.BUSINESS_ARCHITECT,
                AgentFteRole.TOPOLOGY_SYNTHESIS,
                AgentFteRole.OPF_MICROSERVICE_ARCHITECT,
                AgentFteRole.DATA_ARCHITECT,
                AgentFteRole.SRE_ARCHITECT,
                AgentFteRole.DEVSECOPS_ARCHITECT,
                AgentFteRole.COMPLIANCE_VALIDATION,
                AgentFteRole.TOPOLOGY_SYNTHESIS,
                AgentFteRole.OPF_MICROSERVICE_ARCHITECT,
                AgentFteRole.STAKEHOLDER_SIGNOFF,
                AgentFteRole.STAKEHOLDER_SIGNOFF,
                AgentFteRole.STAKEHOLDER_SIGNOFF,
                AgentFteRole.CODE_AUDIT_TELEMETRY
        ), coordinator.roles);
        assertTrue(coordinator.prompts.get(1).contains("W3C traceability register"));
        assertTrue(coordinator.prompts.get(1).contains("epochSeconds="));
        assertTrue(coordinator.prompts.get(1).contains("epochMillis="));
        assertTrue(coordinator.prompts.get(1).contains("occurredAt="));
        assertTrue(coordinator.prompts.get(4).contains("12-factor"));
        assertTrue(coordinator.prompts.get(7).contains("CI/CD"));
        assertTrue(coordinator.prompts.get(11).contains("epoch fields"));
        assertTrue(coordinator.prompts.get(12).contains("epoch fields"));
        assertTrue(coordinator.prompts.get(13).contains("epoch fields"));
        assertTrue(coordinator.prompts.get(11).contains("Slack collaboration updates"));
        assertTrue(coordinator.prompts.get(12).contains("Jira HITL approval tasks"));
        assertTrue(coordinator.prompts.get(13).contains("Confluence"));
        assertTrue(coordinator.prompts.get(14).contains("skill upgrades"));
    }

    private static class FakeHarnessCoordinator extends FteHarnessCoordinator {
        private final List<AgentFteRole> roles = new ArrayList<>();
        private final List<String> prompts = new ArrayList<>();

        FakeHarnessCoordinator() {
            super(null, null, null, null, null);
        }

        @Override
        public String dispatchTask(AgentFteRole role, String taskPrompt) {
            roles.add(role);
            prompts.add(taskPrompt);
            return role.name() + "_DONE";
        }
    }
}
