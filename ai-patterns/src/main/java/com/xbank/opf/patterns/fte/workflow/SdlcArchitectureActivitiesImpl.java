package com.xbank.opf.patterns.fte.workflow;

import com.xbank.opf.patterns.fte.AgentFteRole;
import com.xbank.opf.patterns.fte.FteHarnessCoordinator;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.time.Instant;

@Component
public class SdlcArchitectureActivitiesImpl implements SdlcArchitectureActivities {

    private static final Logger log = LoggerFactory.getLogger(SdlcArchitectureActivitiesImpl.class);

    private final FteHarnessCoordinator coordinator;

    public SdlcArchitectureActivitiesImpl(FteHarnessCoordinator coordinator) {
        this.coordinator = coordinator;
    }

    @Override
    public String executeIngestion(String jiraPrdInput) {
        return dispatch(AgentFteRole.AUTONOMOUS_INGESTION,
                "Process this PRD/BRD/Jira context into sanitized OPF evidence, business intent, constraints, acceptance criteria, and source links: "
                        + jiraPrdInput);
    }

    @Override
    public String createTraceabilityRegister(String ingestedContext) {
        Instant traceEpoch = Instant.now();
        return dispatch(AgentFteRole.AUTONOMOUS_INGESTION,
                "Create an end-to-end W3C traceability register for this OPF intake. Include traceparent/tracestate propagation, epochSeconds, epochMillis, occurredAt UTC timestamp, Jira issue keys, Confluence page IDs, Git commit/PR IDs, CI run IDs, evidence IDs, agent role IDs, and regulated decision IDs. Seed epoch fields with epochSeconds="
                        + traceEpoch.getEpochSecond()
                        + ", epochMillis="
                        + traceEpoch.toEpochMilli()
                        + ", occurredAt="
                        + traceEpoch
                        + ": "
                        + ingestedContext);
    }

    @Override
    public String executeBusinessArchitecture(String ingestedContext) {
        return dispatch(AgentFteRole.BUSINESS_ARCHITECT,
                "Translate the OPF PRD/BRD into business capabilities, UAECB/Nebras domain epics, LFI/TPP/customer journeys, API family scope, non-functional expectations, and acceptance criteria: "
                        + ingestedContext);
    }

    @Override
    public String executeTopology(String ingestedContext) {
        return dispatch(AgentFteRole.TOPOLOGY_SYNTHESIS,
                "Create the system topology, dependency map, C4 container/component model, interface contract inventory, CMDB alignment, and deployment topology based on: "
                        + ingestedContext);
    }

    @Override
    public String executeOpfMicroserviceArchitecture(String architectureContext) {
        return dispatch(AgentFteRole.OPF_MICROSERVICE_ARCHITECT,
                "Create OPF microservice HLD/LLD using UAECB domain-driven design, Java/Spring hexagonal ports and adapters, 12-factor runtime config, ACL boundaries, mediator/outbox integration, JVM tuning, resilience, and load assumptions: "
                        + architectureContext);
    }

    @Override
    public String executeDataArchitecture(String microserviceDesign) {
        return dispatch(AgentFteRole.DATA_ARCHITECT,
                "Create regulated LFI data architecture for each OPF microservice. Include aggregate ownership, database-per-service decisions, silver-copy strategy, lineage, retention, encryption, tokenization, privacy controls, migration sequencing, and data lifecycle evidence: "
                        + microserviceDesign);
    }

    @Override
    public String executeSreArchitecture(String operationalContext) {
        return dispatch(AgentFteRole.SRE_ARCHITECT,
                "Review the OPF HLD/LLD and data design for operational excellence. Produce SLO/SLI targets, DORA telemetry, T-shirt sizing from Nebras/HITL estimates, capacity posture, JVM runtime guidance, failure modes, runbooks, and next-release Jira add-ons: "
                        + operationalContext);
    }

    @Override
    public String executeDevSecOps(String releaseContext) {
        return dispatch(AgentFteRole.DEVSECOPS_ARCHITECT,
                "Create brand-agnostic DevSecOps flows from CMDB, HLD/LLD, deployment destination, and regulated controls. Include CI/CD stages, SAST, SCA, secret scan, IaC scan, image scan, SBOM, policy gates, approval gates, deployment strategy, rollback, and evidence artifacts: "
                        + releaseContext);
    }

    @Override
    public String executeCompliance(String lldContext) {
        return dispatch(AgentFteRole.COMPLIANCE_VALIDATION,
                "Validate the OPF delivery pack against CBUAE Open Finance, CAAP/FAPI2, PCI DSS, privacy, audit, AI security, memory write safety, zero-trust, and evidence-generation rules. Raise blocking remediations before implementation or release: "
                        + lldContext);
    }

    @Override
    public String createArchitectureDecisions(String evidenceContext) {
        return dispatch(AgentFteRole.TOPOLOGY_SYNTHESIS,
                "Create architecture decision records with owner, status, context, options, decision, consequences, controls, test evidence, diagram links, and trace IDs for this delivery pack: "
                        + evidenceContext);
    }

    @Override
    public String createTddHexagonalImplementationPlan(String designContext) {
        return dispatch(AgentFteRole.OPF_MICROSERVICE_ARCHITECT,
                "Create the TDD implementation plan for 12-factor Java/Spring OPF microservices. Start from domain tests, then application use-case tests, adapter tests, OpenAPI contract tests, security tests, observability tests, and deployment smoke tests. Keep domain logic inside aggregates/value objects and isolate frameworks behind adapters: "
                        + designContext);
    }

    @Override
    public String coordinateSlackCollaboration(String collaborationContext) {
        return dispatch(AgentFteRole.STAKEHOLDER_SIGNOFF,
                "Prepare Slack collaboration updates for the agent SDLC flow. Include per-agent handoff summaries, blockers, decisions, trace IDs, epoch fields, Jira links, Confluence links, and required HITL actions. Do not approve irreversible changes without Jira approval: "
                        + collaborationContext);
    }

    @Override
    public String requestHitlJiraApproval(String approvalContext) {
        return dispatch(AgentFteRole.STAKEHOLDER_SIGNOFF,
                "Create Jira HITL approval tasks for the Front Deployed Engineer, ARB, CAB, risk, compliance, and product owners. Include acceptance criteria, trace ID, epoch fields, evidence links, approver decisions, SLA, rollback plan, and required sign-off before deployment: "
                        + approvalContext);
    }

    @Override
    public String publishConfluenceDocumentation(String documentationContext) {
        return dispatch(AgentFteRole.STAKEHOLDER_SIGNOFF,
                "Publish the approved OPF documentation pack to Confluence. Include PRD/BRD analysis, HLD, LLD, ADRs, C4/sequence diagrams, API contracts, TDD evidence, DevSecOps evidence, traceability matrix with epoch fields, CAB/ARB decisions, and open gaps: "
                        + documentationContext);
    }

    @Override
    public String updateDeploymentSkillsAndMemory(String deploymentContext) {
        return dispatch(AgentFteRole.CODE_AUDIT_TELEMETRY,
                "After deployment, update each agent memory with sanitized evidence, deployment outcomes, production telemetry, DORA/SLO results, lessons learned, and proposed skill upgrades. Route skill upgrades through the existing Temporal HITL approval flow before committing memory changes: "
                        + deploymentContext);
    }

    private String dispatch(AgentFteRole role, String prompt) {
        log.info("Executing SDLC activity role={} promptLength={}", role, prompt != null ? prompt.length() : 0);
        return coordinator.dispatchTask(role, prompt);
    }
}
