package com.xbank.opf.patterns.fte.workflow;

import io.temporal.activity.ActivityOptions;
import io.temporal.common.RetryOptions;
import io.temporal.workflow.Saga;
import io.temporal.workflow.Workflow;

import java.time.Duration;

public class SdlcArchitectureWorkflowImpl implements SdlcArchitectureWorkflow {

    private static final ActivityOptions DEFAULT_OPTIONS = ActivityOptions.newBuilder()
            .setStartToCloseTimeout(Duration.ofMinutes(10))
            .setRetryOptions(RetryOptions.newBuilder()
                    .setInitialInterval(Duration.ofSeconds(1))
                    .setBackoffCoefficient(2.0)
                    .setMaximumAttempts(3)
                    .setDoNotRetry(
                            IllegalArgumentException.class.getName(),
                            IllegalStateException.class.getName()
                    )
                    .build())
            .build();

    private final SdlcArchitectureActivities activities = Workflow.newActivityStub(
            SdlcArchitectureActivities.class,
            DEFAULT_OPTIONS
    );

    private final SdlcCompensationActivities compensationActivities = Workflow.newActivityStub(
            SdlcCompensationActivities.class,
            DEFAULT_OPTIONS
    );

    @Override
    public String executeEndToEndArchitecture(String jiraPrdInput) {
        Saga saga = new Saga(new Saga.Options.Builder().setParallelCompensation(false).build());
        try {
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
            saga.addCompensation(compensationActivities::compensateWorkflowStep, "slack-collaboration", slackCollaboration);
            String jiraApproval = activities.requestHitlJiraApproval(slackCollaboration + "\n" + devSecOps + "\n" + compliance);
            saga.addCompensation(compensationActivities::compensateWorkflowStep, "jira-approval", jiraApproval);
            String confluencePublication = activities.publishConfluenceDocumentation(architectureDecisions + "\n" + tddImplementation + "\n" + jiraApproval);
            saga.addCompensation(compensationActivities::compensateWorkflowStep, "confluence-publication", confluencePublication);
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
        } catch (RuntimeException ex) {
            saga.compensate();
            throw ex;
        }
    }
}
