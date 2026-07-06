package com.xbank.opf.patterns.fte.workflow;

import io.temporal.client.WorkflowClient;
import io.temporal.client.WorkflowOptions;
import io.temporal.testing.TestWorkflowEnvironment;
import io.temporal.worker.Worker;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class SdlcArchitectureWorkflowImplTest {

    private TestWorkflowEnvironment testEnv;
    private Worker worker;
    private WorkflowClient workflowClient;

    static class TestSdlcActivities implements SdlcArchitectureActivities {
        private final StringBuilder calls = new StringBuilder();

        @Override
        public String executeIngestion(String jiraPrdInput) {
            calls.append("ingestion>");
            return "Ingested Context for: " + jiraPrdInput;
        }

        @Override
        public String createTraceabilityRegister(String ingestedContext) {
            calls.append("traceability>");
            return "traceparent=00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01; epochSeconds=1783209600; epochMillis=1783209600000; occurredAt=2026-07-05T00:00:00Z";
        }

        @Override
        public String executeBusinessArchitecture(String ingestedContext) {
            calls.append("business>");
            return "Business capability map and executable epics";
        }

        @Override
        public String executeTopology(String ingestedContext) {
            calls.append("topology>");
            return "Generated LLD for " + ingestedContext;
        }

        @Override
        public String executeOpfMicroserviceArchitecture(String architectureContext) {
            calls.append("microservice>");
            return "OPF HLD/LLD with DDD bounded contexts, hexagonal ports, ACL, mediator, and 12-factor runtime";
        }

        @Override
        public String executeDataArchitecture(String microserviceDesign) {
            calls.append("data>");
            return "Regulated data lifecycle, silver-copy ownership, retention, and lineage";
        }

        @Override
        public String executeSreArchitecture(String operationalContext) {
            calls.append("sre>");
            return "SLOs, DORA metrics, T-shirt sizing, JVM posture, and resilience actions";
        }

        @Override
        public String executeDevSecOps(String releaseContext) {
            calls.append("devsecops>");
            return "CI/CD gates, SAST, SCA, IaC, image scan, policy, evidence, and deployment destination";
        }

        @Override
        public String executeCompliance(String lldContext) {
            calls.append("compliance>");
            return "Validated LLD! Zero violations.";
        }

        @Override
        public String createArchitectureDecisions(String evidenceContext) {
            calls.append("adr>");
            return "ADR pack with context, decision, consequences, owner, and test links";
        }

        @Override
        public String createTddHexagonalImplementationPlan(String designContext) {
            calls.append("tdd>");
            return "TDD backlog for domain tests, application ports, adapters, OpenAPI contracts, and observability";
        }

        @Override
        public String coordinateSlackCollaboration(String collaborationContext) {
            calls.append("slack>");
            return "Slack thread plan with agent handoffs, decisions, blockers, and trace IDs";
        }

        @Override
        public String requestHitlJiraApproval(String approvalContext) {
            calls.append("jira>");
            return "Jira HITL approval request assigned to Front Deployed Engineer";
        }

        @Override
        public String publishConfluenceDocumentation(String documentationContext) {
            calls.append("confluence>");
            return "Confluence publication manifest for HLD, LLD, ADRs, diagrams, tests, and evidence";
        }

        @Override
        public String updateDeploymentSkillsAndMemory(String deploymentContext) {
            calls.append("memory>");
            return "Deployment memory write and skill-evolution proposal queued for HITL approval";
        }

        String calls() {
            return calls.toString();
        }
    }

    private TestSdlcActivities activities;

    @BeforeEach
    void setUp() {
        testEnv = TestWorkflowEnvironment.newInstance();
        worker = testEnv.newWorker("SDLC_TASK_QUEUE");
        worker.registerWorkflowImplementationTypes(SdlcArchitectureWorkflowImpl.class);

        // Register custom test activities
        activities = new TestSdlcActivities();
        worker.registerActivitiesImplementations(activities);

        testEnv.start();
        workflowClient = testEnv.getWorkflowClient();
    }

    @AfterEach
    void tearDown() {
        testEnv.close();
    }

    @Test
    void testExecuteEndToEndArchitecture() {
        SdlcArchitectureWorkflow workflow = workflowClient.newWorkflowStub(
                SdlcArchitectureWorkflow.class,
                WorkflowOptions.newBuilder().setTaskQueue("SDLC_TASK_QUEUE").build()
        );

        String result = workflow.executeEndToEndArchitecture("New Credit Card API Requirements");

        assertEquals("""
                SDLC E2E Complete
                Traceability: traceparent=00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01; epochSeconds=1783209600; epochMillis=1783209600000; occurredAt=2026-07-05T00:00:00Z
                Business Architecture: Business capability map and executable epics
                Topology: Generated LLD for Business capability map and executable epics
                OPF Microservice HLD/LLD: OPF HLD/LLD with DDD bounded contexts, hexagonal ports, ACL, mediator, and 12-factor runtime
                Data Architecture: Regulated data lifecycle, silver-copy ownership, retention, and lineage
                SRE Architecture: SLOs, DORA metrics, T-shirt sizing, JVM posture, and resilience actions
                DevSecOps: CI/CD gates, SAST, SCA, IaC, image scan, policy, evidence, and deployment destination
                Compliance: Validated LLD! Zero violations.
                Architecture Decisions: ADR pack with context, decision, consequences, owner, and test links
                TDD Hexagonal Implementation: TDD backlog for domain tests, application ports, adapters, OpenAPI contracts, and observability
                Slack Collaboration: Slack thread plan with agent handoffs, decisions, blockers, and trace IDs
                Jira HITL Approval: Jira HITL approval request assigned to Front Deployed Engineer
                Confluence Publication: Confluence publication manifest for HLD, LLD, ADRs, diagrams, tests, and evidence
                Deployment Skill And Memory Update: Deployment memory write and skill-evolution proposal queued for HITL approval
                """, result);
        assertEquals(
                "ingestion>traceability>business>topology>microservice>data>sre>devsecops>compliance>adr>tdd>slack>jira>confluence>memory>",
                activities.calls()
        );
    }
}
