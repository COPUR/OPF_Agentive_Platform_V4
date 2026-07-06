# Agent-FTE RACI Matrix V4

This document defines responsibility, accountability, consultation, and information flow for the employed OPF Agent-FTE workforce and the architecture/governance document set.

The executable workforce source of truth is `AgentFteCatalog` in `ai-patterns`. This RACI matrix is the governance-facing view used by architecture, delivery, CAB/ARB, risk, compliance, and the Front Deployed Engineer.

## RACI Legend

| Code | Meaning | Rule |
|---|---|---|
| R | Responsible | Performs the work and produces the artifact or evidence. |
| A | Accountable | Owns final acceptance. For regulated or irreversible actions, this must be a human approval role. |
| C | Consulted | Provides required input before acceptance. |
| I | Informed | Receives status, evidence, or decision output. |

## Accountability Rule

Agents can be responsible for analysis, design, evidence generation, and implementation recommendations. Agents must not be solely accountable for production deployment, architecture exceptions, regulated memory writes, credential changes, or risk/compliance derogations.

The Front Deployed Engineer is accountable for HITL operational approval. ARB, CAB, risk, compliance, product, and engineering leadership remain accountable for their formal governance decisions.

## Employed Agent-FTE Roster

| Agent | Role Enum | Employment ID | Employment Status | Primary Responsibility |
|---|---|---|---|---|
| Agent 1 | `AUTONOMOUS_INGESTION` | `FTE-AI-1001` | Employed Agent-FTE | PRD/Jira/Confluence/Nebras intake, evidence normalization, traceability register seed. |
| Agent 2 | `TOPOLOGY_SYNTHESIS` | `FTE-AI-1002` | Employed Agent-FTE | C4 topology, dependency map, CMDB alignment, ADR drafting. |
| Agent 3 | `COMPLIANCE_VALIDATION` | `FTE-AI-1003` | Employed Agent-FTE | CBUAE, PCI DSS, privacy, security, AI safety, and audit evidence validation. |
| Agent 4 | `STAKEHOLDER_SIGNOFF` | `FTE-AI-1004` | Employed Agent-FTE | Slack coordination, Jira HITL approvals, ARB/CAB evidence, Confluence publication. |
| Agent 5 | `CODE_AUDIT_TELEMETRY` | `FTE-AI-1005` | Employed Agent-FTE | DORA, code audit telemetry, SRE feedback, deployment memory and skill update evidence. |
| Agent 6 | `OPF_MICROSERVICE_ARCHITECT` | `FTE-AI-1006` | Employed Agent-FTE | OPF HLD/LLD, DDD bounded contexts, hexagonal ports/adapters, ACL, mediator, JVM guidance. |
| Agent 7 | `DEVSECOPS_ARCHITECT` | `FTE-AI-1007` | Employed Agent-FTE | CI/CD, SAST/SCA/IaC/container gates, SBOM, deployment strategy, rollback evidence. |
| Agent 8 | `DATA_ARCHITECT` | `FTE-AI-1008` | Employed Agent-FTE | Data lifecycle, aggregate ownership, silver copies, lineage, retention, encryption. |
| Agent 9 | `SRE_ARCHITECT` | `FTE-AI-1009` | Employed Agent-FTE | SLO/SLI, T-shirt sizing, reliability design, resilience actions, operational runbooks. |
| Agent 10 | `BUSINESS_ARCHITECT` | `FTE-AI-1010` | Employed Agent-FTE | Business capability mapping, OPF epics, Nebras/LFI/TPP standards translation. |

## Agent Employment Lifecycle RACI

| Employment Activity | R | A | C | I |
|---|---|---|---|---|
| Define or change Agent-FTE role catalogue | Agent2, Agent4 | Front Deployed Engineer | Engineering lead, ARB, risk, compliance | CIO/CTO, delivery leads |
| Add or retire an Agent-FTE role | Agent4 | Front Deployed Engineer, ARB | Agent2, Agent3, engineering lead, risk, compliance | CAB, product, platform operations |
| Seed identity profile and RBAC role mapping | Agent4 | Front Deployed Engineer | IAM owner, Agent3, security architecture | Agent-FTE owner, platform operations |
| Configure credential/vault path | Agent7 | Front Deployed Engineer, security owner | IAM owner, Agent3, platform operations | CAB, engineering lead |
| Provision memory session and long-term memory scope | Agent1, Agent5 | Front Deployed Engineer | Agent3, data owner, privacy owner, Agent8 | Agent-FTE owner, audit |
| Approve skill-source learning set | Agent2, Agent6, Agent7, Agent8, Agent9, Agent10 | Front Deployed Engineer, ARB | Agent3, engineering lead, risk, compliance | Delivery leads |
| Run skill evolution proposal | Agent5 | Front Deployed Engineer | Agent3, affected Agent-FTE owner, engineering lead | Audit, delivery leads |
| Approve regulated memory write | Agent5 | Front Deployed Engineer, data owner | Agent3, Agent8, privacy owner | Audit, platform operations |
| Revoke agent identity or freeze memory writes | Agent7, Agent5 | Front Deployed Engineer, security owner | Agent3, platform operations, legal/audit | CAB, CIO/CTO |
| Review Agent-FTE economics and token budget | Agent5 | Front Deployed Engineer, platform owner | Agent7, finance, engineering lead | CIO/CTO, delivery leads |

## Document Ownership RACI

| Document / Artifact | R | A | C | I |
|---|---|---|---|---|
| `README.md` master documentation index | Agent2, Agent4 | Front Deployed Engineer | Agent6, Agent7, Agent8, Agent9, Agent10 | All stakeholders |
| `docs/business_context_and_regulations_v4.md` | Agent10, Agent3 | Business owner, compliance owner | Agent1, Agent6, risk | ARB, CAB, engineering leads |
| `docs/functional_requirements_v4.md` | Agent10, Agent6 | Product owner, engineering lead | Agent3, Agent7, Agent8, Agent9 | ARB, CAB, delivery leads |
| `docs/non_functional_requirements_v4.md` | Agent7, Agent9, Agent3 | Engineering lead, risk owner | Agent5, Agent6, Agent8, platform operations | ARB, CAB, audit |
| `docs/system_architecture_v4.md` | Agent2, Agent6 | ARB | Agent7, Agent8, Agent9, Agent3 | CIO/CTO, engineering leads |
| `docs/technology_architecture_v4.md` | Agent2, Agent7 | Engineering lead, ARB | Agent6, Agent8, Agent9, security owner | CAB, platform operations |
| `docs/data_architecture_v4.md` | Agent8 | Data owner | Agent3, Agent6, privacy owner, SRE | ARB, audit |
| `docs/hld_document_v4.md` | Agent6, Agent2 | ARB | Agent10, Agent7, Agent8, Agent9, Agent3 | CIO/CTO, delivery leads |
| `docs/lld_document_v4.md` | Agent6 | Engineering lead | Agent2, Agent7, Agent8, Agent9, Agent3 | ARB, delivery leads |
| `docs/api_and_ai_anatomy_v4.md` | Agent6, Agent2 | Engineering lead | Agent3, Agent7, Agent10 | API owners, security |
| Versioned OpenAPI contract | Agent6 | API owner | Agent3, Agent7, engineering lead | TPP/developer portal owners |
| `docs/agent_fte_workforce_v4.md` | Agent4, Agent2 | Front Deployed Engineer | Agent3, engineering lead, risk, compliance | All Agent-FTE stakeholders |
| `docs/agent_fte_raci_matrix_v4.md` | Agent4, Agent2 | Front Deployed Engineer | Agent3, Agent6, Agent7, Agent8, Agent9, Agent10 | ARB, CAB, delivery leads |
| `docs/agentive_sdlc_workflow_v4.md` | Agent4, Agent2 | Front Deployed Engineer | Agent1, Agent3, Agent6, Agent7, Agent8, Agent9, Agent10 | CIO/CTO, ARB, CAB |
| `docs/w3c_traceability_v4.md` | Agent1, Agent5 | Front Deployed Engineer, audit owner | Agent3, Agent7, platform operations | ARB, CAB, compliance |
| `docs/architecture_decisions/*` | Agent2 | ARB | Agent3, Agent6, Agent7, Agent8, Agent9, Agent10 | CIO/CTO, delivery leads |
| `docs/arb_document_v4.md` | Agent2, Agent4 | ARB | Agent3, Agent6, Agent7, Agent8, Agent9, Agent10 | CIO/CTO, CAB |
| `docs/cab_document_v4.md` | Agent4, Agent7 | CAB | Agent3, Agent5, Agent6, Agent9, platform operations | CIO/CTO, delivery leads |
| `docs/deployment_plan_v4.md` | Agent7, Agent9 | Platform owner, CAB | Agent3, Agent6, SRE, security owner | Engineering leads |
| `docs/delivery_standard_v4.md` | Agent4, Agent7 | Engineering lead, Front Deployed Engineer | Agent3, Agent5, Agent6 | All delivery contributors |
| `docs/gap_todo_v4.md` | Agent4, Agent5 | Front Deployed Engineer | Agent3, Agent6, Agent7, Agent8, Agent9, Agent10 | Delivery leads, ARB, CAB |
| `docs/diagrams/README.md` and PlantUML sources | Agent2, Agent6 | ARB | Agent7, Agent8, Agent9, Agent10 | Engineering leads |
| `docs/baas_provider_integration_system_design_v4.md` | Agent6, Agent2 | ARB | Agent3, Agent7, Agent8, Agent9, Agent10 | BaaS provider integration stakeholders |
| `docs/baas_provider_integration_lld_v4.md` | Agent6 | Engineering lead | Agent2, Agent3, Agent7, Agent8, Agent9 | BaaS provider integration stakeholders |

## SDLC Evidence RACI

| SDLC Output | R | A | C | I |
|---|---|---|---|---|
| PRD/BRD ingestion evidence | Agent1 | Business owner | Agent10, Agent3 | Delivery leads |
| Business capability map and executable epics | Agent10 | Product owner | Agent1, Agent3, Agent6 | ARB, engineering leads |
| C4 context/container/component diagrams | Agent2, Agent6 | ARB | Agent7, Agent8, Agent9 | Engineering leads |
| OPF microservice HLD/LLD | Agent6 | ARB, engineering lead | Agent2, Agent3, Agent7, Agent8, Agent9, Agent10 | CAB, product |
| Data lifecycle and silver-copy contracts | Agent8 | Data owner | Agent3, Agent6, privacy owner | ARB, audit |
| DevSecOps pipeline and release gates | Agent7 | CAB, security owner | Agent3, Agent5, Agent9, platform operations | CIO/CTO, engineering leads |
| SLO/SLI, T-shirt sizing, and resilience review | Agent9 | SRE/platform owner | Agent5, Agent6, Agent7 | CAB, engineering leads |
| Compliance validation and remediation evidence | Agent3 | Compliance owner, risk owner | Agent6, Agent7, Agent8, Agent10 | ARB, CAB, audit |
| ADR generation and decision trace | Agent2 | ARB | Agent3, Agent6, Agent7, Agent8, Agent9, Agent10 | CIO/CTO, delivery leads |
| TDD implementation backlog | Agent6 | Engineering lead | Agent3, Agent7, Agent8, Agent9 | Delivery team |
| Slack collaboration summaries | Agent4 | Front Deployed Engineer | All active Agent-FTEs | Delivery stakeholders |
| Jira HITL approval tasks | Agent4 | Front Deployed Engineer | ARB, CAB, risk, compliance, product, engineering | CIO/CTO |
| Confluence publication manifest | Agent4 | Front Deployed Engineer | Agent2, Agent3, Agent6, Agent7, Agent8, Agent9, Agent10 | All stakeholders |
| Deployment memory and skill updates | Agent5 | Front Deployed Engineer | Agent3, Agent7, Agent8, affected Agent-FTE owner | Audit, platform operations |

## Control Notes

- Every row that changes risk, security, compliance, deployment, identity, or regulated memory requires Jira HITL approval.
- Slack can distribute summaries and blockers, but it is not an approval system.
- Confluence receives approved documentation packs only; draft outputs remain linked to Jira and pull requests.
- RACI changes must update this document, the workforce catalogue when role boundaries change, and the gap backlog when a governance gap is opened or closed.
