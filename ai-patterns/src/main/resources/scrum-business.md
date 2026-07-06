# OPF Agentive SDLC And Scrum Mapping

This resource maps business intake, scrum execution, and architecture governance to the current OPF_Agentive_Platform_V4 codebase.

## Business Intake And Backlog Mapping

| Business Activity | Current OPF Component | Notes |
|---|---|---|
| PRD/BRD and Jira intake | `SdlcArchitectureWorkflow.executeEndToEndArchitecture` | Durable Temporal workflow entry point for agentive delivery. |
| Evidence normalization | `SdlcArchitectureActivities.executeIngestion` | Routes to Agent1 `AUTONOMOUS_INGESTION`. |
| Business capability mapping | `SdlcArchitectureActivities.executeBusinessArchitecture` | Routes to Agent10 `BUSINESS_ARCHITECT`. |
| Topology and dependency synthesis | `SdlcArchitectureActivities.executeTopology` | Routes to Agent2 `TOPOLOGY_SYNTHESIS`. |
| OPF microservice HLD/LLD | `SdlcArchitectureActivities.executeOpfMicroserviceArchitecture` | Routes to Agent6 `OPF_MICROSERVICE_ARCHITECT`. |
| Data lifecycle design | `SdlcArchitectureActivities.executeDataArchitecture` | Routes to Agent8 `DATA_ARCHITECT`. |
| DevSecOps design | `SdlcArchitectureActivities.executeDevSecOps` | Routes to Agent7 `DEVSECOPS_ARCHITECT`. |
| SRE/DORA review | `SdlcArchitectureActivities.executeSreArchitecture` | Routes to Agent9 `SRE_ARCHITECT`. |
| Compliance validation | `SdlcArchitectureActivities.executeCompliance` | Routes to Agent3 `COMPLIANCE_VALIDATION`. |
| HITL sign-off and publication | `SdlcArchitectureActivities.requestHitlJiraApproval` and `publishConfluenceDocumentation` | Routes to Agent4 `STAKEHOLDER_SIGNOFF`; Jira remains the approval ledger. |

## Scrum And Governance Cycle

| Ceremony / Governance Step | Agent-FTE Ownership | Output |
|---|---|---|
| Sprint planning | Agent10, Agent6 | Capability epics, use-case boundaries, TDD backlog. |
| Daily delivery review | Agent5, Agent7 | DORA, CI/CD, scan, and blocker evidence. |
| Architecture review | Agent2, Agent6, Agent8, Agent9 | HLD/LLD, C4 diagrams, data design, SLO sizing. |
| Compliance review | Agent3 | CBUAE, FAPI/CAAP, PCI DSS, privacy, and AI safety validation. |
| CAB/ARB approval | Agent4 with Front Deployed Engineer | Jira approval records, Confluence publication, release evidence. |
| Retrospective and learning | Agent5 | Sanitized memory updates and skill-evolution proposals through HITL approval. |

## Guardrails

- Agent output is evidence and recommendation until human approval is captured.
- Slack is informational; Jira is the approval ledger.
- Confluence receives approved documentation packs.
- Memory writes require sanitization, trust scoring, and HITL approval when they affect future agent behavior.
