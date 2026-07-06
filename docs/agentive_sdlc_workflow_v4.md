# OPF Agentive SDLC Workflow V4

This document defines the governed PRD/BRD-to-production workflow when a business unit raises an OPF requirement through Jira, supported by Confluence business context, CMDB topology, Nebras reports, and Front Deployed Engineer HITL approval.

![Agentive SDLC Workflow](diagrams/rendered/Agentive_SDLC_Workflow_v4.svg)

![Agent Roles Across ADM And SDLC Cycles](diagrams/rendered/Agent_SDLC_ADM_Role_Sequence_v4.svg)

![Probabilistic to Deterministic Sandwich Sequence](diagrams/rendered/Probabilistic_Deterministic_Sandwich_Sequence_v4.svg)

## Scope

The workflow turns one business requirement into a complete regulated delivery pack:

- Business architecture epics and OPF capability map.
- HLD, LLD, C4 diagrams, sequence diagrams, and API contracts.
- Architecture Decision Records with owner, status, consequences, test evidence, and trace IDs.
- TDD-first 12-factor Java/Spring hexagonal DDD implementation plan.
- W3C traceability with epoch seconds/milliseconds across Jira, Confluence, Slack, Git, CI/CD, Temporal, agents, and runtime evidence.
- DevSecOps pipeline, security gates, deployment strategy, rollback, and CAB evidence.
- Slack collaboration threads and Jira HITL approval tasks.
- Confluence publication manifest.
- Deployment-time memory and skill evolution updates for each Agent-FTE.
- Model-agnostic MCP/harness handoff envelopes for agent communication, tool calls, memory scopes, model routes, HITL gates, and evidence IDs.
- Probabilistic-to-deterministic sandwich status for AI-generated side-effect candidates: accepted, deterministic fallback, or HITL required.

## Durable Workflow

The executable workflow is `SdlcArchitectureWorkflow` in `ai-patterns`. It is intentionally modeled as Temporal activities so external side effects remain outside deterministic workflow replay.

The ADM/SDLC role sequence maps motivation and the end-to-end solution lifecycle into both governance cycles and delivery execution:

| Cycle Area | Agent Roles | Output |
|---|---|---|
| ADM Preliminary and Architecture Vision / SDLC Discover | Agent1, Agent10 | Sanitized evidence, business motivation, value thesis, capability map. |
| ADM Business Architecture / SDLC Plan | Agent10, Agent3 | Customer/LFI/TPP journeys, early risk and compliance concerns. |
| ADM Information Systems Architecture / SDLC Design | Agent2, Agent6, Agent8 | C4 topology, OPF HLD/LLD, DDD domains, data ownership, lineage, silver-copy design. |
| ADM Technology Architecture / SDLC Engineer | Agent9, Agent7, Agent6 | SLO/SLI, T-shirt sizing, JVM guidance, CI/CD design, TDD implementation backlog. |
| ADM Opportunities, Solutions, Migration / SDLC Build | Agent3, Agent4 | Remediations, derogations, Jira HITL approval tasks. |
| ADM Implementation Governance / SDLC Test and Release | Agent7, Agent4 | Tests, scans, rendered diagrams, published Confluence evidence, CAB package. |
| ADM Architecture Change Management / SDLC Operate and Learn | Agent5, Agent9 | DORA/ROI telemetry, SLO feedback, memory/skill proposals, next-release Jira backlog. |

| Step | Agent | Activity | Required Output |
|---|---|---|---|
| 1 | Agent1 `AUTONOMOUS_INGESTION` | `executeIngestion` | Sanitized PRD/BRD/Jira evidence, acceptance criteria, constraints, source links. |
| 2 | Agent1 `AUTONOMOUS_INGESTION` | `createTraceabilityRegister` | W3C traceparent/tracestate register, epoch seconds/milliseconds, UTC occurrence time, and evidence correlation IDs. |
| 3 | Agent10 `BUSINESS_ARCHITECT` | `executeBusinessArchitecture` | OPF business capability map, epics, journeys, API family scope. |
| 4 | Agent2 `TOPOLOGY_SYNTHESIS` | `executeTopology` | C4 topology, dependencies, CMDB alignment, contract inventory. |
| 5 | Agent6 `OPF_MICROSERVICE_ARCHITECT` | `executeOpfMicroserviceArchitecture` | OPF HLD/LLD, DDD bounded contexts, ports/adapters, ACL, mediator/outbox, JVM guidance. |
| 6 | Agent8 `DATA_ARCHITECT` | `executeDataArchitecture` | Data ownership, silver copies, lineage, retention, encryption, lifecycle controls. |
| 7 | Agent9 `SRE_ARCHITECT` | `executeSreArchitecture` | SLO/SLI, DORA, T-shirt sizing, capacity, resilience, runbooks. |
| 8 | Agent7 `DEVSECOPS_ARCHITECT` | `executeDevSecOps` | CI/CD stages, scans, policies, SBOM, deployment destination, rollback and evidence. |
| 9 | Agent3 `COMPLIANCE_VALIDATION` | `executeCompliance` | CBUAE/FAPI/CAAP/PCI/privacy/AI safety validation and remediations. |
| 10 | Agent2 `TOPOLOGY_SYNTHESIS` | `createArchitectureDecisions` | ADR pack with options, decisions, consequences, controls, test links. |
| 11 | Agent6 `OPF_MICROSERVICE_ARCHITECT` | `createTddHexagonalImplementationPlan` | Red-green-refactor backlog by domain, application, adapter, contract, security, and observability test layer. |
| 12 | Agent4 `STAKEHOLDER_SIGNOFF` | `coordinateSlackCollaboration` | Slack thread plan with agent handoffs, blockers, trace IDs, decisions, and HITL asks. |
| 13 | Agent4 `STAKEHOLDER_SIGNOFF` | `requestHitlJiraApproval` | Jira approval tasks for Front Deployed Engineer, ARB, CAB, risk, compliance, and product. |
| 14 | Agent4 `STAKEHOLDER_SIGNOFF` | `publishConfluenceDocumentation` | Confluence page manifest for all designs, diagrams, ADRs, tests, scans, and evidence. |
| 15 | Agent5 `CODE_AUDIT_TELEMETRY` | `updateDeploymentSkillsAndMemory` | Sanitized memory updates, telemetry, DORA/SLO outcomes, and skill-evolution proposals. |

## 12-Factor Hexagonal DDD Development

Every generated microservice must follow this build order:

1. Write failing domain tests for aggregates, value objects, domain services, consent/risk/payment rules, and invariants.
2. Add application use-case tests with fake secondary ports.
3. Implement primary ports, command/query objects, and application services.
4. Add secondary ports for persistence, BaaS provider ACLs, Kafka/outbox, audit, policy, and telemetry.
5. Add adapters only after ports are stable: REST controllers, JPA/Mongo repositories, WebClient clients, Kafka producers/consumers, and security configuration.
6. Validate OpenAPI, error models, idempotency, correlation IDs, and consent-bound authorization.
7. Keep config, credentials, endpoints, profiles, and feature toggles externalized through environment or secret stores.
8. Emit structured logs, traces, metrics, and audit events to stdout or the platform collector.

## Slack, Jira, And Confluence

Slack is the collaboration bus, not the approval system. Agent4 posts summarized handoffs, blockers, decisions, and trace links to the configured delivery channel. Any irreversible action must be represented by a Jira approval task.

Agent-to-agent work is exchanged through structured envelopes rather than provider-specific chat transcripts. The required fields, model routing ladder, memory-write rules, and MCP tool gates are defined in [AI-Native MCP Agent Communication](ai-native.md).

Jira is the HITL approval ledger. The Front Deployed Engineer owns approvals for architecture exceptions, production deployment, skill upgrades, memory-bank writes containing new reusable patterns, and risk/compliance derogations.

Confluence is the documentation publication target. Generated pages must include the PRD/BRD interpretation, HLD, LLD, ADRs, diagrams, API contracts, test evidence, scan evidence, traceability matrix, CAB/ARB decisions, and open gaps.

## DevSecOps Flow

![Agentive DevSecOps Pipeline](diagrams/rendered/Agentive_DevSecOps_Pipeline_v4.svg)

The CI/CD line gates production promotion on:

- Maven and npm build/test results.
- Hexagonal boundary checks for domain package dependency purity.
- OpenAPI version and contract smoke validation.
- PlantUML render and markdown link validation.
- Secret scanning, dependency scanning, IaC scanning, and container/image scanning.
- Evidence generation for ADR, ARB, CAB, Jira approval, Confluence publication, and audit.
- Environment promotion through sandbox, SIT, UAT, pre-production, and production with explicit HITL gates.

## Acceptance Criteria

- The Temporal workflow completes all 15 agentive activities in order.
- All sensitive agent actions have W3C trace context, epoch fields, and evidence IDs.
- Slack messages are informational and link to Jira approval records.
- Agent handoffs and MCP tool calls use model-agnostic harness envelopes rather than direct provider-specific prompt relay.
- AI-generated outputs pass deterministic sandwich exit before memory writes, code/document publication, deployment action, or provider-facing side effects.
- Jira approval records are required before deployment, skill upgrades, and regulated memory writes.
- Confluence receives the approved documentation pack, not draft-only artifacts.
- CI/CD blocks promotion when tests, architecture checks, security scans, documentation checks, or approval evidence fail.
- Deployment updates agent memory only after sanitization, trust scoring, and HITL-controlled skill evolution.
