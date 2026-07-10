# OPF_Agentive_Platform_V4 Technical Appendix

## Architecture Source Set

The deck and briefing were grounded in the repository documentation, diagrams, source, configuration, and CI files, especially:

- `README.md`
- `docs/hld_document_v4.md`
- `docs/lld_document_v4.md`
- `docs/system_architecture_v4.md`
- `docs/technology_architecture_v4.md`
- `docs/data_architecture_v4.md`
- `docs/functional_requirements_v4.md`
- `docs/non_functional_requirements_v4.md`
- `docs/agent_economics_v4.md`
- `docs/architecture_quality_review_v4.md`
- `docs/business_context_and_regulations_v4.md`
- `docs/agent_fte_workforce_v4.md`
- `docs/agent_fte_raci_matrix_v4.md`
- `docs/agentive_sdlc_workflow_v4.md`
- `docs/w3c_traceability_v4.md`
- `docs/baas_provider_integration_system_design_v4.md`
- `docs/baas_provider_integration_lld_v4.md`
- `docs/architecture_decisions/README.md`
- `.github/workflows/change-evidence.yml`
- `.github/workflows/opf-devsecops-v4.yml`

## Runtime And Delivery Architecture

| Area | Current Baseline | Target / Hardening |
|---|---|---|
| API | Versioned OpenAPI contract for developer, internal SCA, TPP provisioning, and AISP account routes. | Full Open Finance API family coverage, error model hardening, gateway quotas, audit logging. |
| Identity | Spring Security resource-server gates and JWT claim authorization. | DPoP, mTLS, CAAP/FAPI2 executable controls, Kong policy parity. |
| Consent | Create, read, authorize, revoke, expire, re-authenticate signal, and scope validation. | Mongo persistence, resource binding, live BaaS provider consent decision integration. |
| Agentive SDLC | Temporal workflow from PRD/BRD intake to evidence, approvals, publication, and memory updates. | Live Jira, Slack, Confluence, CMDB, evidence-store adapters. |
| BaaS provider integration | System design, LLD, typed ACL port model, C4 diagrams, sequence flows, CI/CD design. | Local BaaS provider stubs, contract tests, live account/loan/payment/risk adapters. |
| Resilience | Temporal baseline, mediator scaffold, Kafka topology, outbox design. | Transactional outbox, retry, DLQ, idempotency, compensation, DR/BCP runbooks. |
| Observability | W3C traceability and epoch design. | OpenTelemetry, SLO/SLI, DORA dashboards, audit events across gateway to BaaS provider. |
| Agent Economics | `AiEconomicsCalculator`, `FteCostOptimizer`, Agent-FTE RACI, and planning token estimate. | Actual token telemetry, atomic budget updates, model route metrics, prompt optimization policy, and quality-adjusted ROI dashboards. |
| Deterministic semantic reuse | `SemanticCacheGate`, `SemanticCachePolicy`, deterministic embeddings, privacy-scoped keys, freshness checks, in-memory adapter, and hit/miss/write telemetry. | Production pgvector adapter, persisted trace/epoch telemetry, trust scoring, retention policy, and cache SLOs. |
| Probabilistic-to-deterministic sandwich | `ProbabilisticToDeterministicSandwich` integrated in `ModelAgnosticHarness`; accepted, degraded, or HITL-required behavior before memory persistence. | Concrete OpenAPI/MCP schema validation, policy-as-code, real confidence telemetry, memory trust scoring, and side-effect-specific thresholds. |
| JVM / High Load | Java 17, Spring Boot 3.x, Temporal/Kafka topology, OpenShift target. | Service-class heap, GC, queue, worker, Kafka, backpressure, graceful shutdown, and isolation policies. |

The refreshed deck now uses 42 slides. Slides 1-6 establish the CEC-level investment, motivation, architecture equation, and human accountability model. Slides 7-13 add the requested CEC-to-HLD operating views: Enterprise Context Architecture, Technology Control Spine, Agent-FTE Operating Model, AI Security Control Plane, Agent ROI Scorecard, BaaS provider ACL boundary, and Agent Skill Promotion Spine. Slides 14-19 provide the HLD bridge with minimalist C4-style component views for bounded contexts, resource access, payment, ACL, and agentive evidence. Slides 20-23 close the core technical narrative on data, workforce, economics, and traceability. Slides 24-26 add the use-case maturity inventory, OPF use-case domain map, and capability roadmap, separating implemented baselines from partial scaffolds and intended business capabilities. Slides 27-34 add the technical and business exception-path chapter: exception operating model, use-case exception catalogues, and domain playbooks for TPP/consent, AISP, loans, payments, and agentive SDLC. Slides 35-37 continue the hardening and holistic MCP Nebras-to-Agentive-Platform route across AI Security, deterministic semantic-cache reuse, AI Gateway routing, sandwich exit, Agent-FTE execution, BaaS ACL, evidence, memory, trace, and epoch. Slides 38-42 convert the HLD case into an investment and decision close: reusable control factory, CapEx/OpEx, ROI, Project Codex as the OPF system codex, and leadership approval.

## Agent-FTE Operating Model

The employed Agent-FTE catalogue has 10 roles:

1. Agent1 `AUTONOMOUS_INGESTION`
2. Agent2 `TOPOLOGY_SYNTHESIS`
3. Agent3 `COMPLIANCE_VALIDATION`
4. Agent4 `STAKEHOLDER_SIGNOFF`
5. Agent5 `CODE_AUDIT_TELEMETRY`
6. Agent6 `OPF_MICROSERVICE_ARCHITECT`
7. Agent7 `DEVSECOPS_ARCHITECT`
8. Agent8 `DATA_ARCHITECT`
9. Agent9 `SRE_ARCHITECT`
10. Agent10 `BUSINESS_ARCHITECT`

Agents are responsible for analysis, design, evidence generation, and implementation recommendations. Production deployment, regulated memory writes, credential changes, derogations, and architecture exceptions require human accountability through the Front Deployed Engineer and formal governance owners.

The latest harness implementation adds `SemanticCacheGate` before model routing and `ProbabilisticToDeterministicSandwich` after model inference inside `ModelAgnosticHarness`. This converts repeated safe prompts into deterministic reuse when cache policy passes, and converts model output into accepted, deterministic fallback, or HITL-required behavior before the response is returned or persisted to memory.

## Diagram Set Reviewed And Rendered

All PlantUML sources under `docs/diagrams/*.puml` were regenerated to SVG and PNG. The deck now uses native wire-light executive views for the OPF context and BaaS provider container slides, derived from the refreshed C4 source set rather than embedding dense rendered diagrams.

The HLD extension added and rendered these wire-light component views:

- `opf_technology_control_spine_v4.puml`
- `opf_agent_fte_operating_model_v4.puml`
- `ai_security_control_plane_v4.puml`
- `semantic_cache_gate_component_v4.puml`
- `semantic_cache_route_sequence_v4.puml`
- `opf_use_case_exception_paths_v4.puml`
- `mcp_nebras_agentive_platform_flow_v4.puml`
- `probabilistic_deterministic_sandwich_model_v4.puml`
- `probabilistic_deterministic_sandwich_sequence_v4.puml`
- `opf_agent_roi_scorecard_v4.puml`
- `opf_agent_skill_promotion_spine_v4.puml`
- `opf_cec_to_hld_progression_v4.puml`
- `opf_bounded_context_component_map_v4.puml`
- `opf_resource_access_c4_component_v4.puml`
- `opf_payment_c4_component_v4.puml`
- `opf_acl_provider_c4_component_v4.puml`
- `opf_acl_ddd_tactical_model_v4.puml`
- `opf_agentive_evidence_c4_component_v4.puml`

The validated source set also includes C4 context/container/component, agent identity, event ingestion, deployment sandbox, MCP Nebras, BaaS provider resource/payment sequences, CI/CD pipeline, Agentive SDLC, W3C traceability, DevSecOps pipeline, agent economy, and CEC investment strategy diagrams. Slide 18 now uses the tactical ACL DDD render to show the implemented account-query proof point behind the HLD component model.

## CI/CD Gates Reflected In The Deck

The DevSecOps design gates include Maven tests, npm builds, architecture boundary smoke checks, OpenAPI version checks, PlantUML render checks, Markdown local link checks, change-evidence verification, gitleaks, Trivy filesystem/IaC scanning, and deployment evidence manifest generation with traceability, epoch fields, ADR registry, Jira HITL approval, and Confluence publication references.

## Exception-Path Design Basis

The added exception chapter maps every intended OPF use-case family to one probable technical exception and one probable business exception, then shows deterministic handling patterns for each domain:

- TPP and consent: proof/SCA failure and high-risk or revoked consent, handled through fail-closed authorization, safe errors, HITL remediation, and traceable deny evidence.
- AISP resource access: BaaS provider timeout or stale silver copy and consent/resource mismatch, handled through circuit breakers, freshness checks, data minimization, and observable 403/503/stale-safe outcomes.
- Loans: payoff quote or schedule freshness failure and entitlement/eligibility denial, handled through source revalidation, validity windows, policy reason codes, and no model override.
- Payments: timeout after accepted payment command and consent/funds/sanctions/cutoff decline, handled through transactional outbox, saga, idempotent consumer, reconciliation, compensation, DLQ, and status projection.
- Agentive SDLC: DLP, route, cache, budget, schema, confidence, or memory-trust failure and HITL/CAB rejection, handled through AI Security, deterministic route-down, sandwich exit, write freeze, and approved skill promotion only.

## External Research Used For Strategy Framing

The refreshed motivation, trend, and exception-handling slides use current public sources from CBUAE/Open Finance UAE, OpenID Foundation FAPI 2.0, OWASP LLM Top 10, AWS and Azure Well-Architected reliability guidance, FSB, BCBS/BIS, McKinsey, Deloitte, and Gartner. These sources support the thesis that Open Finance delivery, agentic AI adoption, AI risk governance, resilience engineering, and software operating-model economics are converging.
