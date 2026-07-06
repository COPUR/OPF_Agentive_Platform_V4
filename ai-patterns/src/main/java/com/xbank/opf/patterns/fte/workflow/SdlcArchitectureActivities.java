package com.xbank.opf.patterns.fte.workflow;

import io.temporal.activity.ActivityInterface;
import io.temporal.activity.ActivityMethod;

@ActivityInterface
public interface SdlcArchitectureActivities {

    @ActivityMethod
    String executeIngestion(String jiraPrdInput);

    @ActivityMethod
    String createTraceabilityRegister(String ingestedContext);

    @ActivityMethod
    String executeBusinessArchitecture(String ingestedContext);

    @ActivityMethod
    String executeTopology(String ingestedContext);

    @ActivityMethod
    String executeOpfMicroserviceArchitecture(String architectureContext);

    @ActivityMethod
    String executeDataArchitecture(String microserviceDesign);

    @ActivityMethod
    String executeSreArchitecture(String operationalContext);

    @ActivityMethod
    String executeDevSecOps(String releaseContext);

    @ActivityMethod
    String executeCompliance(String lldContext);

    @ActivityMethod
    String createArchitectureDecisions(String evidenceContext);

    @ActivityMethod
    String createTddHexagonalImplementationPlan(String designContext);

    @ActivityMethod
    String coordinateSlackCollaboration(String collaborationContext);

    @ActivityMethod
    String requestHitlJiraApproval(String approvalContext);

    @ActivityMethod
    String publishConfluenceDocumentation(String documentationContext);

    @ActivityMethod
    String updateDeploymentSkillsAndMemory(String deploymentContext);
}
