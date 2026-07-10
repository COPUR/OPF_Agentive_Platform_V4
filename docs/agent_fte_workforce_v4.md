# Agent-FTE Workforce V4

This document is the architecture-facing catalogue for the OPF_Agentive_Platform_V4 Agent-FTE workforce. The executable source of truth is `AgentFteCatalog` in `ai-patterns`; this document explains the operating model, learned source patterns, and OPF domain boundaries.

For responsibility and governance ownership across documents, agent employment lifecycle, and SDLC evidence outputs, see [Agent-FTE RACI Matrix](agent_fte_raci_matrix_v4.md).

## Source Repositories Reviewed

The skillset research cache was built from shallow local snapshots under `/tmp/opf-agent-skillset-research` and the FINOS organization index. The following external sources informed the catalogue:

| Skill Area | Sources | Patterns Applied To OPF |
|---|---|---|
| Java and software design | [iluwatar/java-design-patterns](https://github.com/iluwatar/java-design-patterns), [QDenka/awesome-software-design](https://github.com/QDenka/awesome-software-design) | Hexagonal ports, DDD tactical patterns, anti-corruption layer, circuit breaker, backpressure, CQRS, event sourcing, API gateway, architecture decision discipline. |
| DevSecOps | [devsecops/awesome-devsecops](https://github.com/devsecops/awesome-devsecops), [hahwul/DevSecOps](https://github.com/hahwul/DevSecOps), [praveensirvi1212/DevSecOps-project](https://github.com/praveensirvi1212/DevSecOps-project), [devopsbulletin/devops-roadmap](https://github.com/devopsbulletin/devops-roadmap), [paulveillard/cybersecurity-architecture](https://github.com/paulveillard/cybersecurity-architecture) | Threat modeling, SAST/DAST/SCA, Trivy/container scanning, SonarQube quality gates, Vault-backed secrets, Kubernetes deployment gates, cloud security, CI/CD evidence. |
| Microservices and data | [microservices-patterns/ftgo-application](https://github.com/microservices-patterns/ftgo-application), [mfornos/awesome-microservices](https://github.com/mfornos/awesome-microservices), [rodrigorodrigues/microservices-design-patterns](https://github.com/rodrigorodrigues/microservices-design-patterns), [sqshq/piggymetrics](https://github.com/sqshq/piggymetrics) | Service-per-domain, API gateway, service discovery, externalized config, health checks, circuit breaker, load balancer, database-per-service, aggregate ownership, saga/outbox patterns. |
| Open Finance and SRE | [quantmind/awesome-open-finance](https://github.com/quantmind/awesome-open-finance), [OpenBankProject/OBP-API](https://github.com/OpenBankProject/OBP-API), [FINOS](https://github.com/finos), [last9/awesome-sre-agents](https://github.com/last9/awesome-sre-agents), [dastergon/awesome-sre](https://github.com/dastergon/awesome-sre) | Open banking/open finance resource modeling, regulated engineering evidence, architecture-as-code, SLOs, reliability reviews, capacity sizing, DORA/SRE feedback loops. |
| Business architecture and standards | [envoyproxy/envoy](https://github.com/envoyproxy/envoy), [FINOS](https://github.com/finos), [ozoneapi/nebras-api-specs](https://github.com/ozoneapi/nebras-api-specs) | Gateway/proxy policy thinking, FINOS financial services operating models, Nebras API Hub/LFI/TPP mapping, standards-to-epic translation. |
| Compliance | [OWASP/www-project-pci-dss-toolkit](https://github.com/OWASP/www-project-pci-dss-toolkit), [paulveillard/cybersecurity-architecture](https://github.com/paulveillard/cybersecurity-architecture) | Developer-first compliance automation, exportable audit evidence, secure telemetry, PCI DSS control evidence, cybersecurity architecture review. |

## Employed Agents

| Agent | Role | Primary Mission | Key Collaborators |
|---|---|---|---|
| Agent 1 | `AUTONOMOUS_INGESTION` | Parse Jira, Confluence, Nebras, and Open Finance events into sanitized structured evidence. | Agent6, Agent8 |
| Agent 2 | `TOPOLOGY_SYNTHESIS` | Query CMDB and architecture metadata for logical topology, dependency, and contract mapping. | Agent6, Agent9 |
| Agent 3 | `COMPLIANCE_VALIDATION` | Validate CBUAE, PCI DSS, security, and audit evidence before execution. | Agent7, Agent10 |
| Agent 4 | `STAKEHOLDER_SIGNOFF` | Coordinate HITL Front Deployed Engineer, CAB, ARB, and stakeholder sign-off records. | Agent6, Agent7 |
| Agent 5 | `CODE_AUDIT_TELEMETRY` | Act as SRE/DORA agent for code audit, reliability refactor targets, and Jira add-ons. | Agent7, Agent9 |
| Agent 6 | `OPF_MICROSERVICE_ARCHITECT` | Generate OPF microservice HLD/LLD boilerplate using CBUAE Open Finance domain decomposition, DDD, hexagonal ports, ACL invocation, mediator integration, silver-copy resilience, JVM optimization, and load estimates. | Agent4, Agent8, Agent9 |
| Agent 7 | `DEVSECOPS_ARCHITECT` | Build brand-agnostic full-stack DevSecOps controls from CMDB, HLD/LLD, deployment destination, and stack evidence. | Agent3, Agent5, Agent9 |
| Agent 8 | `DATA_ARCHITECT` | Analyze Agent6 LLDs and Jira/Confluence bibles to define per-microservice data requirements, lifecycle, lineage, retention, encryption, and silver-copy contracts for a regulated LFI. | Agent3, Agent6 |
| Agent 9 | `SRE_ARCHITECT` | Use Nebras/Open Finance operational data and HLD/LLD estimates to assign T-shirt sizes, SLO/SLI targets, resilience controls, and operational excellence actions per OPF microservice. | Agent5, Agent6, Agent7 |
| Agent 10 | `BUSINESS_ARCHITECT` | Translate Nebras, FINOS, gateway, LFI/TPP, and product capability requirements into executable architecture epics and interface expectations. | Agent3, Agent6 |

## OPF Microservices Architecture Line

The OPF microservices layer is driven by Agent6 with HITL control from Agent4:

1. Agent1 normalizes Nebras reports, Jira records, Confluence bibles, CMDB extracts, and HITL estimates.
2. Agent2 supplies topology and dependency context.
3. Agent6 creates HLD/LLD slices for each OPF domain microservice using DDD bounded contexts, hexagonal ports/adapters, ACL integration, mediator commands, silver-copy reads, and optimized JVM/service guidance.
4. Agent8 converts Agent6 LLD output into data ownership, retention, encryption, lineage, and lifecycle requirements.
5. Agent9 estimates T-shirt size, SLO/SLI, capacity, JVM tuning, and resilience posture.
6. Agent7 turns the stack and deployment target into DevSecOps gates, pipeline controls, IaC checks, policy checks, and evidence capture.
7. Agent3 validates compliance and risk evidence.
8. Agent4 captures HITL Front Deployed Engineer decisions and stakeholder sign-off.

## Demand Timing Model

Agent-FTE activation is intentionally split into three timing modes so the platform can reduce delivery latency without losing governance:

| Timing Mode | Trigger | Primary Agents | Governance Intent |
|---|---|---|---|
| Eager-demand | T0 intake events such as Jira PRD/BRD creation, Nebras report arrival, or CMDB delta. | Agent1, Agent10, Agent3, Agent5 | Pre-build sanitized evidence, business motivation, early compliance posture, trace, and budget baseline. |
| On-demand | T1 artifact gates such as HLD/LLD, ADR, API contract, HITL refinement, or Confluence publication. | Agent2, Agent6, Agent8, Agent7, Agent4 | Generate governed architecture artifacts only when the workflow reaches the relevant decision point. |
| Load-demand | T2 continuous operational signals such as queue depth, token burn, CI/CD backlog, SLO pressure, incident signals, or repeated rework. | Agent5, Agent7, Agent9 | Scale review, release, reliability, economics, and next-release backlog work based on measurable load. |

![Agent-FTE Component Demand Timing](diagrams/rendered/Agent_FTE_Component_Demand_Timing_v4.svg)

## Agent Economy Responsibilities

| Economic Control | Responsible Agents | Human Accountability | Notes |
|---|---|---|---|
| Token and cost telemetry | Agent5 | Front Deployed Engineer, platform owner | Attribute estimated and actual spend by role, trace, epoch, Jira epic, and artifact. |
| Prompt optimization policy | Agent5, Agent7 | Front Deployed Engineer | Stateless replicated policy; no central optimizer single point of failure. |
| Model route selection | Agent5, Agent3 | Risk, compliance, engineering lead | Prefer deterministic logic, cache, SLM, foundational LLM, then HITL. |
| JVM and capacity economics | Agent9, Agent7 | SRE/platform owner | Keep core APIs isolated from agent/AI memory and inference workloads. |
| ROI evidence | Agent5, Agent4, Agent10 | CEC, product owner, finance | Measure lead time, rework avoided, evidence reuse, risk defects, and token spend per approved package. |

## Guardrails

- Agent-FTE catalog changes require tests in `AgentFteCatalogTest`, onboarding coverage in `FteCoordinatorTest`, and identity coverage in `AgentIdentityProfileTest`.
- Agents that can create deployment, security, architecture, data, or regulated evidence changes must route through HITL sign-off for irreversible actions.
- Long-term memory writes remain a security boundary: prompts, retrieved context, and generated architecture artifacts must be sanitized and provenance-tagged before persistence.
- DevSecOps and SRE recommendations must be evidence-backed by HLD/LLD, CMDB, logs/metrics, Nebras report data, or explicit HITL estimates.

## Skills Gained And Promoted

| Date | Agent-FTE | Skill Gain | Evidence |
|---|---|---|---|
| 2026-07-10 | Agent6 `OPF_MICROSERVICE_ARCHITECT` | Promoted the first concrete ACL microservice slice from target design to DDD/hexagonal implementation: primary port, application service, typed domain records, provider/silver-copy/audit ports, and exception taxonomy. | `anti-corruption-layer/src/main/java/com/xbank/opf/acl/**`, [OPF ACL Tactical DDD Model](diagrams/rendered/OPF_ACL_DDD_Tactical_Model_v4.svg) |
| 2026-07-10 | Agent7 `DEVSECOPS_ARCHITECT` | Upgraded coverage tooling to JaCoCo 0.8.15 and established an executable 86% instruction coverage gate for the covered Java slices. | `cognitive-layer/pom.xml`, `anti-corruption-layer/pom.xml`, `opf-nebras-java-sdk/pom.xml`, `mvn verify` |
| 2026-07-10 | Agent9 `SRE_ARCHITECT` | Added deterministic technical-failure behavior for BaaS provider outage: fresh silver-copy fallback or explicit unavailable outcome with evidence. | `ProviderAccountQueryServiceTest`, `InMemorySilverCopyAccountAdapterTest` |
| 2026-07-10 | Agent5 `CODE_AUDIT_TELEMETRY` | Replaced ACL console output with structured provider/audit logs carrying trace ID, interaction ID, epoch, consent ID, TPP ID, outcome, and reason code. | `BaaSProviderAdapter`, `StructuredAclAuditAdapter` |
