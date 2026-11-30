# High-Level Design (HLD)
**Project:** OPF_Agentive_Platform_V4

## 1. Executive Summary
The OPF_Agentive_Platform_V4 translates provider core banking requests into governed CBUAE Open Finance capabilities while creating a repeatable architecture and evidence factory. The investment thesis is not "more AI"; it is faster regulated delivery with lower rework, stronger audit evidence, controlled Agent-FTE economics, and clear HITL accountability.

![CEC Agentive Investment Strategy](diagrams/rendered/CEC_Agentive_Investment_Strategy_v4.svg)

![OPF Enterprise Context Architecture](diagrams/rendered/OPF_Enterprise_Context_Architecture_v4.svg)

The OPF Enterprise Context Architecture is the CEC-to-HLD context bridge for the platform. It maps business intent, regulation, data, technology, integration, operations, governance, and people context to named Agent-FTE ownership across ADM-style architecture phases, while keeping requirements, evidence, traceability, and Front Deployed Engineer HITL approval at the center.

## 2. Architecture Context
![System Context](diagrams/rendered/C4_Context_v4.svg)

## 3. Core Workflows (Agentive Flows)

Instead of hardcoded APIs, core flows are represented by dynamic **Agent Workflows**:
- **AI-Native Bibles:** [AI-Native Architecture Pillars Bible](ai-native-pillars.md) governs the strategic AI-native principles, while [AI-Native MCP Agent Communication](ai-native.md) governs the runtime MCP, harness, memory, HITL, traceability, and evidence contract.
- **MCP Server Flow**: Autonomous agents interact with the platform through the MCP server, discovering tools (`nebras_initiate_consent`, `nebras_execute_salary_batch`) and executing banking intents via JSON-RPC only after the model-agnostic harness validates identity, scope, budget, schema, DLP, traceability, and HITL requirements. See [AI-Native MCP Agent Communication](ai-native.md).
- **TPP Admission**: Autonomous review of third-party onboarding evidence, with high-risk applications routed to a Human-in-the-Loop reviewer before `TppProvisioningService` issues IdP credentials through a local or Keycloak adapter.
- **Account Retrieval (`GET /open-banking/v3.1/aisp/accounts`)**: The cognitive layer enters through `OpenFinanceController`, delegates to `FetchAccountsUseCase`, and crosses the `OpenFinanceWorkflowPort` into a local or Temporal workflow adapter.
- **Payment Initiation (`POST /open-banking/v3.1/pisp/domestic-payments`)**: Target PISP flow. It remains a roadmap capability behind the mediator/outbox and ACL hardening backlog.
- **Consent Generation (SCA)**: `ConsentManagementService` owns consent creation, authorisation, expiry, revocation, re-authentication signalling, and requested-scope validation.
- **Regulated API Token Boundary**: `ApiSecurityConfig` protects internal, developer, and Open Finance API families with stateless OAuth2 resource-server rules. `JwtClaimAuthorizationManager` enforces configured issuer, audience, scope, identity type, token expiry, and client binding before controller/use-case execution.
- **Autonomous Event Ingestion**: `AgentIngestionKafkaListener` continuously polls OpenFinance webhooks and delegates them strictly to the `AUTONOMOUS_INGESTION` Agent-FTE role, completely bypassing synchronous REST flows.
- **Agent-FTE Architecture Factory**: `AgentFteCatalog` employs 10 roles. Agent6 creates OPF microservice HLD/LLD boilerplate using CBUAE Open Finance domain decomposition, DDD, hexagonal ports, ACL/mediator integration, silver-copy resilience, JVM guidance, and HITL estimates. Agents7-10 cover DevSecOps, data lifecycle, SRE sizing, and business architecture.
- **Agent Economy Control Loop**: Agent5, Agent7, and Agent9 govern token budget, route selection, JVM/resource capacity, cost telemetry, and quality-adjusted ROI. Prompt optimization is a replicated harness policy with deterministic fallback, not a central synchronous LLM provider.
- **Deterministic Reuse / Semantic Cache Gate**: `ModelAgnosticHarness` now checks `SemanticCacheGate` after sanitizer and AI Security policy screening and before model routing. The gate applies cache-key policy, deterministic embedding generation, privacy partitioning, freshness checks, hit/miss/stale telemetry, and write-back rejection for fallback/HITL outputs.
- **Agentive SDLC PRD/BRD Flow**: `SdlcArchitectureWorkflow` turns Jira business intake into sanitized evidence, W3C traceability, business architecture, OPF HLD/LLD, data architecture, SRE review, DevSecOps gates, compliance validation, ADRs, TDD implementation backlog, Slack collaboration, Jira HITL approvals, Confluence publication, and deployment-time memory/skill updates. See [OPF Agentive SDLC Workflow](agentive_sdlc_workflow_v4.md).
- **BaaS Provider Integration**: The BaaS provider is treated as the provider system of record for customer, account, loan, payment, and risk capabilities. OPF controllers and IDAP/identity-access enforce consent and trust boundaries, while mediator and ACL isolate BaaS provider calls behind typed ports and adapters. See [BaaS Provider Integration System Design](baas_provider_integration_system_design_v4.md).
- **Use-Case Exception Paths**: Every OPF domain slice has a paired technical and business exception path. TPP/consent, AISP resources, loans, payments, and agentive SDLC exceptions fail closed or degrade deterministically, preserve W3C trace and epoch evidence, and route disputed or regulated side effects through HITL. See [OPF Use-Case Exception Paths](use_case_exception_paths_v4.md).

## 4. High-Level Components
- **Kong API Gateway (North-South):** Secures incoming REST TPP traffic and manages OAuth2/OIDC boundaries.
- **Kong AI Gateway:** DB-less sandbox gateway target for AI intent routing, prompt/tool policy checks, and rate limiting.
- **Cognitive Layer (Spring Boot + Temporal ports):** Orchestrates Open Finance account access and TPP admission workflow boundaries.
- **Identity Access Service:** Implements SCA consent lifecycle, TPP admission provisioning, typed MongoDB documents/adapters, Spring Security JWT claim gates, `DpopProofValidator`, `Fapi2JarmAndJweService` (PKCE S256, JARM, JWE), `ApiSunsetAndDeprecationFilter` (RFC 8594 Sunset + `traceparent`), and `DeveloperPortalSandboxController` (`/portal/sandbox/*`) with hexagonal ports.
- **Agent-FTE Workforce:** Ten cataloged agents with seeded identities, memory sessions, token budgets, prompts, skill sources, and collaboration boundaries.
- **Agentive SDLC Workflow:** Temporal delivery workflow that coordinates Agent1-Agent10 from Jira PRD/BRD intake through Confluence-published evidence and deployment memory updates.
- **Agent Economy And Prompt Optimization:** `AiEconomicsCalculator` and `FteCostOptimizer` (concurrency-safe per-role `ReentrantLock`) paired with stateless `PromptOptimizationPolicy`; production hardening requires actual token telemetry, model-route metrics, cache metrics, and trace-linked economics evidence. See [Agent Economics](agent_economics_v4.md).
- **Deterministic Reuse / Semantic Cache:** `SemanticCacheGate`, `SemanticCachePolicy`, `DeterministicEmbeddingGenerator`, `SemanticCacheStorePort`, and `SemanticCacheTelemetryPort` provide the implemented baseline for safe semantic reuse. The in-memory adapter supports tests/local mode; `pgvector` is the production adapter target.
- **Mediator (CQRS/Saga):** Implemented hexagonal transactional outbox (`PersistPaymentCommandUseCase`, `PaymentCommandService`, `PaymentCommand`, `OutboxEvent`, idempotency deduplication, retry/DLQ transitions); live Kafka broker consumer retry/DLQ and Temporal compensation remain in Wave 2.
- **Observability Pack:** [`observability/otel-collector-config.yaml`](../observability/otel-collector-config.yaml) and [`observability/grafana-api-gateway-dashboard.json`](../observability/grafana-api-gateway-dashboard.json) provide the OTel Collector PII-redacting pipeline and Grafana SLO dashboard baseline.
- **Provider Core Systems:** BaaS provider integration via typed ACL ports and adapters.
- **BaaS Provider System:** Target provider integration for account, loan, payment, customer entitlement, and risk APIs through OPF ACL adapters.

## 5. CEC-To-HLD Component Views

The HLD diagram set uses progressive disclosure. CEC-level slides stay business-facing and boundary-oriented, while the HLD section decomposes OPF into component ownership, ports, tests, NFRs, and evidence outputs without dense connector wiring.

| View | Diagram | HLD Purpose |
|---|---|---|
| OPF enterprise context architecture | ![OPF Enterprise Context Architecture](diagrams/rendered/OPF_Enterprise_Context_Architecture_v4.svg) | Connects business intent, context domains, ADM phases, Agent1-Agent10 ownership, and Front Deployed Engineer HITL approval into one CEC-to-HLD operating view. |
| Technology control spine | ![Technology Control Spine](diagrams/rendered/OPF_Technology_Control_Spine_v4.svg) | Shows the governed path from Jira/Nebras demand to gateway controls, Agent-FTE delivery, OPF execution, and traceable evidence publication. |
| AI-native bible governance | ![AI-Native Bible Governance](diagrams/rendered/AI_Native_Bible_Governance_v4.svg) | Shows how the two canonical AI-native bibles govern CODEX, HLD/LLD, data, integration, ARB/CAB, harness execution, Agent-FTE output, and evidence. |
| AI security control plane | ![AI Security Control Plane](diagrams/rendered/AI_Security_Control_Plane_v4.svg) | Makes AI Security explicit across prompt injection detection, streaming DLP, context poisoning, tool-policy allow-lists, compliance gates, HITL escalation, memory writes, and evidence. |
| Probabilistic-to-deterministic sandwich model | ![Probabilistic to Deterministic Sandwich Model](diagrams/rendered/Probabilistic_Deterministic_Sandwich_Model_v4.svg) | Shows deterministic admission, probabilistic reasoning, deterministic exit, validated contracts, memory controls, and evidence for converting AI output into bank-grade decisions. |
| Sandwich runtime sequence | ![Probabilistic to Deterministic Sandwich Sequence](diagrams/rendered/Probabilistic_Deterministic_Sandwich_Sequence_v4.svg) | Shows how MCP or Agent-FTE requests pass through deterministic admission, AI Security, model routing, probabilistic reasoning, sandwich analysis, deterministic exit, evidence, and approved memory writes. |
| Semantic cache gate component | ![Semantic Cache Gate Component](diagrams/rendered/Semantic_Cache_Gate_Component_v4.svg) | Decomposes the first-class deterministic reuse path: sanitizer, AI Security, cache-key policy, embedding generation, privacy-scoped store, telemetry, model route, and sandwich write-back. |
| Semantic cache route sequence | ![Semantic Cache Route Sequence](diagrams/rendered/Semantic_Cache_Route_Sequence_v4.svg) | Shows HIT, MISS, STALE, BYPASS, WRITE_REJECTED, and STORED behavior before and after model routing. |
| Use-case exception paths | ![OPF Use-Case Exception Paths](diagrams/rendered/OPF_Use_Case_Exception_Paths_v4.svg) | Shows the common technical and business exception operating model across OPF use cases, including fail-closed containment, deterministic recovery, evidence, and learning loops. |
| Agent-FTE operating model | ![Agent-FTE Operating Model](diagrams/rendered/OPF_Agent_FTE_Operating_Model_v4.svg) | Defines accountability, workforce responsibilities, and model-agnostic harness controls for identity, memory, budget, tools, approvals, and evidence. |
| Agent-FTE demand timing | ![Agent-FTE Component Demand Timing](diagrams/rendered/Agent_FTE_Component_Demand_Timing_v4.svg) | Shows eager-demand, on-demand, and load-demand activation modes across Agent1-Agent10, harness controls, memory, evidence, and HITL approvals. |
| Agent ROI scorecard | ![Agent ROI Scorecard](diagrams/rendered/OPF_Agent_ROI_Scorecard_v4.svg) | Frames Agent Economy value through speed, quality, risk, economics, reuse, and cost per approved package. |
| Agent skill promotion spine | ![Agent Skill Promotion Spine](diagrams/rendered/OPF_Agent_Skill_Promotion_Spine_v4.svg) | Defines the approved path for deployment outcome review, Agent5 skill proposal, Jira HITL approval, memory/skill update, and rollback-ready audit. |
| Agent ADM/SDLC role sequence | ![Agent Roles Across ADM And SDLC Cycles](diagrams/rendered/Agent_SDLC_ADM_Role_Sequence_v4.svg) | Maps business motivation through ADM governance and SDLC delivery stages, showing which agents own discovery, planning, design, engineering, release, and learning. |
| Model-agnostic MCP agent communication | ![Model-Agnostic MCP Agent Communication](diagrams/rendered/Model_Agnostic_MCP_Agent_Communication_v4.svg) | Defines MCP tool invocation, harness policy, model routing, Temporal execution, memory writes, evidence capture, and provider ACL integration without binding to one LLM provider. |
| CEC-to-HLD progression | ![CEC to HLD Progression](diagrams/rendered/OPF_CEC_To_HLD_Progression_v4.svg) | Shows how investment thesis, operating model, C4 views, LLD contracts, and run evidence align for different governance audiences. |
| OPF bounded contexts | ![OPF Bounded Context Component Map](diagrams/rendered/OPF_Bounded_Context_Component_Map_v4.svg) | Defines microservice ownership across identity/consent, resource access, payment orchestration, provider ACL, and evidence/operations. |
| Resource access | ![Resource Access C4 Component](diagrams/rendered/OPF_Resource_Access_C4_Component_v4.svg) | Separates inbound resource controllers, consent authorization, aggregation, outbound provider ports, adapters, TDD focus, and NFR evidence. |
| Payment orchestration | ![Payment C4 Component](diagrams/rendered/OPF_Payment_C4_Component_v4.svg) | Separates payment command handling, saga orchestration, provider payment port, outbox/status projection, tests, and resilience evidence. |
| Provider ACL | ![ACL Provider C4 Component](diagrams/rendered/OPF_ACL_Provider_C4_Component_v4.svg) | Keeps provider DTO mapping, contract compatibility, route resilience, provider security, and operations inside the anti-corruption boundary. |
| Provider ACL tactical DDD model | ![OPF ACL Tactical DDD Model](diagrams/rendered/OPF_ACL_DDD_Tactical_Model_v4.svg) | Shows the implemented account-query slice: inbound controller, primary port, application service, domain records, provider/silver-copy/audit ports, 12-factor resilience config, and 86% TDD gate. |
| Data and memory lifecycle | ![OPF Data Memory Lifecycle](diagrams/rendered/OPF_Data_Memory_Lifecycle_v4.svg) | Shows BaaS provider source-of-record data, consent visibility, silver copies, transactional outbox, memory banks, semantic cache, evidence, retention, and freeze controls. |
| Agentive evidence | ![Agentive Evidence C4 Component](diagrams/rendered/OPF_Agentive_Evidence_C4_Component_v4.svg) | Defines Jira intake, model routing, memory boundary, publication adapters, guardrails, economics, and audit as first-class components. |

## 6. Key Architectural Decisions
- Use of localized LLMs to maintain Data Sovereignty.
- Bounded context design avoiding "Big Bang" monolith refactoring.
- Prompt optimization is a non-SPOF harness policy and model-routing capability, not a mandatory central LLM provider.
- Probabilistic AI output is converted through the deterministic sandwich model before any side effect, memory write, BaaS provider call, or approval evidence can be accepted.
- `ModelAgnosticHarness` now uses `ProbabilisticToDeterministicSandwich` to turn accepted output, low-confidence fallback, or HITL-required decisions into deterministic response behavior before memory persistence.
- `ModelAgnosticHarness` now uses `SemanticCacheGate` as a deterministic reuse control before model routing and as an approved write-back control after sandwich exit.
- Production approval requires the hardening gates in [Architecture Quality Review](architecture_quality_review_v4.md), especially identity proofing, DPoP/mTLS, repo-wide coverage rollout, atomic economics, prompt/tool security, JVM isolation, observability, and runbooks.
- Production approval requires negative tests and runbooks for the exception catalogue in [OPF Use-Case Exception Paths](use_case_exception_paths_v4.md), especially proof failure, revoked consent, stale silver copy, provider timeout, payment idempotency ambiguity, and AI memory or HITL freeze behavior.
