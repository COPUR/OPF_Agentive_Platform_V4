package com.xbank.opf.patterns.fte.workflow;

import io.temporal.activity.ActivityOptions;
import io.temporal.workflow.Workflow;

import java.time.Duration;

public class SdlcArchitectureWorkflowImpl implements SdlcArchitectureWorkflow {

    private final SdlcArchitectureActivities activities = Workflow.newActivityStub(
            SdlcArchitectureActivities.class,
            ActivityOptions.newBuilder()
                    .setStartToCloseTimeout(Duration.ofMinutes(10))
                    .build()
    );

    @Override
    public String executeEndToEndArchitecture(String jiraPrdInput) {
        String context = activities.executeIngestion(jiraPrdInput);
        String traceability = activities.createTraceabilityRegister(context);
        String businessArchitecture = activities.executeBusinessArchitecture(context);
        String topology = activities.executeTopology(businessArchitecture);
        String microserviceDesign = activities.executeOpfMicroserviceArchitecture(topology);
        String dataArchitecture = activities.executeDataArchitecture(microserviceDesign);
        String sreArchitecture = activities.executeSreArchitecture(microserviceDesign + "\n" + dataArchitecture);
        String devSecOps = activities.executeDevSecOps(microserviceDesign + "\n" + dataArchitecture + "\n" + sreArchitecture);
        String compliance = activities.executeCompliance(devSecOps + "\n" + traceability);
        String architectureDecisions = activities.createArchitectureDecisions(compliance + "\n" + microserviceDesign);
        String tddImplementation = activities.createTddHexagonalImplementationPlan(microserviceDesign + "\n" + architectureDecisions);
        String slackCollaboration = activities.coordinateSlackCollaboration(traceability + "\n" + tddImplementation);
        String jiraApproval = activities.requestHitlJiraApproval(slackCollaboration + "\n" + devSecOps + "\n" + compliance);
        String confluencePublication = activities.publishConfluenceDocumentation(architectureDecisions + "\n" + tddImplementation + "\n" + jiraApproval);
        String skillAndMemoryUpdate = activities.updateDeploymentSkillsAndMemory(confluencePublication + "\n" + traceability);

        return """
                SDLC E2E Complete
                Traceability: %s
                Business Architecture: %s
                Topology: %s
                OPF Microservice HLD/LLD: %s
                Data Architecture: %s
                SRE Architecture: %s
                DevSecOps: %s
                Compliance: %s
                Architecture Decisions: %s
                TDD Hexagonal Implementation: %s
                Slack Collaboration: %s
                Jira HITL Approval: %s
                Confluence Publication: %s
                Deployment Skill And Memory Update: %s
                """.formatted(
                traceability,
                businessArchitecture,
                topology,
                microserviceDesign,
                dataArchitecture,
                sreArchitecture,
                devSecOps,
                compliance,
                architectureDecisions,
                tddImplementation,
                slackCollaboration,
                jiraApproval,
                confluencePublication,
                skillAndMemoryUpdate
        );
    }
}
