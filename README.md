# OPF_Agentive_Platform_V4: The Master Codex

Welcome to the **Agentive Open Finance (BaaS)** platform repository. This document serves as the definitive end-to-end walkthrough for the platform's architecture, implementation, and enterprise governance.

---

## Chapter 1: Executive Summary & The End-to-End Solution
The financial sector is bounded by incumbent core-banking constraints. This platform acts as an **Agentive Translation Layer**, sitting between the BaaS provider estate and the modern **CBUAE Open Finance** specifications.

Rather than relying on static APIs and brittle state machines, this platform utilizes **Autonomous AI Agents** orchestrated via Temporal to deterministically analyze, route, and execute Open Finance intents, all while maintaining absolute Data Sovereignty.

![OPF Enterprise Context Architecture](docs/diagrams/rendered/OPF_Enterprise_Context_Architecture_v4.svg)

![Platform Context](docs/diagrams/rendered/C4_Context_v4.svg)

---

## Chapter 2: The Agent-Native Architecture
Traditional stateless microservices are insufficient for long-running AI workflows. We operate on the **6 Pillars of AI-Native Design**:
1. **Model Cascades (Mixture of Experts)**: Smart routing layers direct simple requests to ultra-fast SLMs before waking up expensive, foundational LLMs (e.g., Llama-3-70B).
2. **Deterministic Reuse / Semantic Caching**: `SemanticCacheGate` checks approved intent embeddings before model routing, using cache-key policy, privacy scoping, freshness checks, and telemetry. The local adapter is in-memory; `pgvector` is the production persistence target.
3. **Graceful Cognitive Degradation**: Circuit breakers gracefully fall back to local, deterministic Java rules if inference fails.
4. **Memory Banks**: Governed agent memory stores approved context, token telemetry, skill evidence, and reusable delivery patterns; silver copies are separate read projections for provider resilience.
5. **The Deterministic Kill Switch**: Hardwired into the Istio Service Mesh. If an anomaly is detected, the agent's SPIFFE ID is revoked and the Temporal pod is instantly scaled to zero.
6. **Probabilistic-to-Deterministic Sandwiching**: Models may classify and propose, but deterministic admission and exit gates decide what becomes an action, memory write, evidence artifact, rule fallback, or HITL escalation.

Two documents are canonical AI-native architecture bibles for this repository:

- [AI-Native Architecture Pillars Bible](docs/ai-native-pillars.md) defines the strategic principles, workload constraints, cognitive security posture, model cascades, graceful degradation, HITL expectations, and AI economics direction.
- [AI-Native MCP Agent Communication](docs/ai-native.md) defines the runtime communication contract for model-agnostic MCP tools, harness envelopes, memory banks, HITL gates, traceability, epoch evidence, and kill-switch behavior.

![AI-Native Bible Governance](docs/diagrams/rendered/AI_Native_Bible_Governance_v4.svg)

![Cognitive Architecture](docs/diagrams/rendered/AI_Cognitive_Architecture_v4.svg)

![AI Security Control Plane](docs/diagrams/rendered/AI_Security_Control_Plane_v4.svg)

![Probabilistic to Deterministic Sandwich Model](docs/diagrams/rendered/Probabilistic_Deterministic_Sandwich_Model_v4.svg)

![Probabilistic to Deterministic Sandwich Sequence](docs/diagrams/rendered/Probabilistic_Deterministic_Sandwich_Sequence_v4.svg)

![Semantic Cache Gate Component](docs/diagrams/rendered/Semantic_Cache_Gate_Component_v4.svg)

![Semantic Cache Route Sequence](docs/diagrams/rendered/Semantic_Cache_Route_Sequence_v4.svg)

---

## Chapter 3: The Tripartite AI Anatomy
Our AI stack uses the **Probabilistic-to-Deterministic Sandwich Pattern**: deterministic admission contracts on top, probabilistic reasoning in the middle, and deterministic exit contracts before any side effect, memory write, or evidence publication.
- **Top slice: deterministic admission** normalizes every prompt, MCP tool call, retrieved memory item, and event into a typed envelope with traceparent, epoch, agent role, side-effect class, schema, consent, RBAC, and budget checks.
- **Deterministic reuse gate** checks semantic-cache HIT/MISS/STALE/BYPASS decisions before model routing.
- **Middle: probabilistic reasoning** allows SLM/LLM synthesis, confidence scoring, and rationale generation after deterministic reuse has failed or been bypassed, but treats the result as a bounded signal rather than an executable fact.
- **Bottom slice: deterministic exit** validates confidence, schema, AI security, PII, memory trust, side-effect class, and HITL requirements before returning an accepted contract, a degraded rule/template path, or a blocked/HITL-required decision. The baseline Java primitive is `ProbabilisticToDeterministicSandwich`.

---

## Chapter 4: Implementation Tiers (The Codebase)
The repository is structured into 6 Maven modules under the root aggregator [`pom.xml`](pom.xml), validated on the **Java 26 JVM runtime** (`Java 21` bytecode target for Spring Boot `3.2.x` ASM compatibility, ByteBuddy `1.17.5`, JaCoCo `0.8.15` with an 86% coverage gate on coverage-gated slices) and organized around clean **Hexagonal (Ports & Adapters)** boundaries:
* **Kong Gateway**: Replaced the previous Spring Gateway pattern with Kong API Gateway (North-South) & Kong AI Gateway (Mesh).
* **`cognitive-layer/`**: Houses `OpenFinanceController` (`GET /open-banking/v3.1/aisp/accounts`), `FetchAccountsUseCase` / `FetchAccountsService`, `OpenFinanceWorkflowPort` (`LocalOpenFinanceWorkflowAdapter` / `TemporalOpenFinanceWorkflowAdapter`), and `PrincipalResolverPort` (`JwtPrincipalResolverAdapter`).
* **`mediator-layer/`**: Implements a hexagonal transactional outbox (`PersistPaymentCommandUseCase`, `PaymentCommandService`, `PaymentCommand`, `OutboxEvent`, idempotency deduplication, retry/DLQ transitions, and `AgentWorkflowOrchestrator`) with a 98.45% JaCoCo gate.
* **`identity-access/party-data-service/`**: Implements SCA consent, TPP admission provisioning, typed MongoDB documents/adapters (`PartyProfileDocument`, `ConsentDocument`, `TppApplicationDocument`), stateless OAuth2 resource-server claim gates, `DpopProofValidator` (RFC 9449), `Fapi2JarmAndJweService` (RFC 7636 PKCE S256, JARM RS256, AES-256-GCM JWE), `ApiSunsetAndDeprecationFilter` (RFC 8594 `Deprecation`/`Sunset`/`Link` on `/v1/` routes + `X-Request-ID` and W3C `traceparent`), and `DeveloperPortalSandboxController` (`/portal/sandbox/status`, `/portal/sandbox/tokens/simulate`, `/portal/sandbox/openapi` with RFC 9457 `ProblemDetail`).
* **`anti-corruption-layer/`**: Compatibility adapters translating modern JSON intents into BaaS provider REST/SOAP payloads behind typed ACL ports. Implemented hexagonal slices include account queries (`ProviderAccountAclController`, `QueryProviderAccountUseCase`, `ProviderAccountQueryService`, provider/silver-copy/audit ports) and payment submissions (`ProviderPaymentAclController`, `SubmitProviderPaymentUseCase`, `ProviderPaymentService`, `BaaSProviderPaymentAdapter`).
* **`ai-patterns/` & `opf-nebras-java-sdk/`**: Houses `ModelAgnosticHarness`, `SemanticCacheGate`, `ProbabilisticToDeterministicSandwich`, `StructuredOpenFinanceSanitizer`, `PiiTokenVault`, `PromptOptimizationPolicy`, concurrency-safe `FteCostOptimizer`, and the Nebras client SDK.
* **`observability/`**: Ships the OpenTelemetry & Grafana baseline pack — [`observability/otel-collector-config.yaml`](observability/otel-collector-config.yaml) (OTLP gRPC `4317` / HTTP `4318`, `attributes/pii_redact` stripping `authorization` and `dpop`, exporting traces to Tempo, logs to Loki, metrics to Prometheus `:8889`) and [`observability/grafana-api-gateway-dashboard.json`](observability/grafana-api-gateway-dashboard.json) (p95 route latency, RFC 9457 4xx/5xx error rate, Kafka outbox lag).
* **`frontend-x-bank-souq/`**: The React/Vite Developer Portal. The `presentation-layer/` Next.js apps remain separate presentation/HITL shells.

---

## Chapter 5: OpenShift Sandbox & Deployment
To simulate the production environment locally without requiring AWS EKS, we utilize a full containerized Service Mesh.

![Local Sandbox Topology](docs/diagrams/rendered/Deployment_Sandbox_v4.svg)

**To boot the OpenShift baseline environment:**
1. `cd infrastructure/sandbox/`
2. `./start-sandbox.sh`
> *Note: This executes `oc apply` against the OpenShift manifests for Keycloak, Temporal, Kafka, and PostgreSQL `pgvector`. The Docker Compose sandbox also defines MongoDB, Redis, Kong, Kong load balancer, and Temporal UI for local topology testing.*

## Chapter 6: TPP Admission & Developer Portal
The Nebras platform requires rigorous background checks for Third Party Providers. This is managed by the React-based Developer Portal (`frontend-x-bank-souq`).

![Developer Portal Architecture](docs/diagrams/rendered/Developer_Portal_Architecture_v4.svg)

### Open Finance Agent Journeys (`OPF-45` / `OPF-33` / `OF-J1`, `OF-J2-REVOKE`, `OF-J2`)
- **`OF-J1` Agent Onboarding & AIS Data View + Instant Revocation** (`@mvp`, `@OF-J1`): End-to-end executable journey (`OfJ1AgentOnboardingJourneyTest` in `identity-access/party-data-service` + `DashboardClient` in `frontend-x-bank-souq`) wired through the OAuth2/JWT + RFC 8705 mTLS security chain (`ApiSecurityConfig`):
  1. TPP onboarding & Keycloak credential provisioning (`POST /internal/keycloak/provision`) + developer sandbox PKCE simulation (`POST /portal/sandbox/tokens/simulate`).
  2. AIS consent creation (`POST /internal/sca/consent`) failing closed (`409 CONSENT_STATE_CONFLICT`) before customer authorization.
  3. Customer LFI authorization (`POST /internal/sca/consent/{consentId}/authorize`), unlocking scope-enforced bounded reads (`GET /open-banking/v3.1/aisp/accounts`, `.../balances`, `.../transactions`; OpenAPI 3.1 contract in [`docs/api/opf-agentive-platform-v4-api-contract-v0.1.0-openapi-3.1.yaml`](docs/api/opf-agentive-platform-v4-api-contract-v0.1.0-openapi-3.1.yaml)).
  4. Instant revocation (`DELETE /internal/sca/consent/{consentId}`) immediately rejecting subsequent AIS reads with `409 CONSENT_STATE_CONFLICT`.
- **`OF-J2-REVOKE` Cumulative Revocation & Permission Guardrails** (`@mvp`, `@mvp2`, `@OF-J2-REVOKE`): Dedicated cumulative regression suite (`OfJ2RevokeJourneyTest`) verifying instant revocation (`Revoked` + `revokedAt`), pending/expired consent refusal (`409`), scope overreach refusal (`403 CONSENT_SCOPE_INSUFFICIENT`), and mTLS `x5t#S256` mismatch refusal (`403`).
- **`OF-J2` Bills & Subscriptions under VRP (`OF-06`, `OF-07`, `OF-10`, `OF-22`, `@mvp`, `@mvp2`, `@mvp3`, `@OF-J2`)**: End-to-end executable journey (`OfJ2VrpBillsJourneyTest` in `identity-access/party-data-service` + `VrpBilling` in `frontend-x-bank-souq`):
  1. Authorised `payments` VRP mandate registration (`POST /open-banking/v3.1/vrp/mandates`) storing server-enforced `maxSinglePaymentAmount`, `periodicLimitAmount`, and `creditorAllowList` with optimistic CAS version checks (`[SR-01]`/`[SR-02]`).
  2. Idempotent recurring bill payment (`POST /open-banking/v3.1/vrp/payments` with `Idempotency-Key`): allow-listed billers settle immediately; unknown/new creditors enter `202 AWAITING_HITL` until operator approval (`POST /internal/sca/vrp/payments/{paymentId}/hitl-approve`).
  3. In-family refund (`POST .../refund`, restoring periodic headroom) and dispute (`POST .../dispute`), with instant consent revocation failing closed (`409 CONSENT_STATE_CONFLICT`).
- **Cumulative Regression Manifest (`OPF-45` / MVP-3)**: Tracked in [`regression/MVP-3.manifest`](regression/MVP-3.manifest) and enforced in CI via `mvn test -Dgroups="mvp|mvp2|mvp3"` + [`scripts/verify_cumulative_manifest.py`](scripts/verify_cumulative_manifest.py) (zero tests deleted, skipped, or weakened).
- **Scale & Volume Controls (`scale-testing-strategy` Layers 1–3)**:
  - Layer 1: Bounded AISP/VRP page sizes via env (`OPF_AISP_MAX_PAGE_SIZE`, `OPF_VRP_MAX_PAGE_SIZE`, default `50`) checked in `AispIoBudgetTest` and `VrpIoBudgetTest`.
  - Layer 2: `OF-J1..J5` nightly conformance/load baseline tracked in Kaneo `OPF-37`.
  - Layer 3: Configurable kill switch & page caps (`OPF_VRP_ENABLED`, `OPF_VRP_MAX_PAGE_SIZE`, `OPF_AISP_MAX_PAGE_SIZE`) + stateless Helm rolling deployment rollback.

## Chapter 7: The AI Agent Interface (MCP Server)
The platform natively exposes its Agentive workflows to external AI agents through the **Model Context Protocol (MCP)**. This interface is model agnostic: MCP clients can be backed by local SLMs, private hosted models, foundational LLMs, deterministic test clients, or HITL fallback. The MCP server is the tool boundary; `FteHarnessCoordinator`, model routing, MemoryBank, budget gates, DLP, traceability, and Jira approval own the trust boundary.

### Guarded MCP Action Tools & ASP Read-Only Catalog (`OPF-35`)
- **OpenAPI-Driven Tool Generation**: [`opf-nebras-mcp-server/src/guarded-actions.ts`](opf-nebras-mcp-server/src/guarded-actions.ts) derives MCP tools (`opf_<operationId>`) directly from [`docs/api/opf-agentive-platform-v4-api-contract-v0.1.0-openapi-3.1.yaml`](docs/api/opf-agentive-platform-v4-api-contract-v0.1.0-openapi-3.1.yaml).
- **Mandatory Guardrails on Mutating Action Tools**: Every `POST`/`PUT`/`PATCH`/`DELETE` action tool enforces non-empty `mandateId` and `idempotencyKey` (rejecting payload-mismatched replays), supports `dryRun` (default `true`, non-mutating preview), and emits CloudEvents outbox metadata (`ce_id`, `ce_type`, `ce_source`, `ce_specversion`, `traceparent`, `mandateid`).
- **Api-Souq-Plus Read-Only Discovery (`PLT-81`)**: Exposes `opf_asp_list_tools` (`catalogMode: "read-only"`, `aspListedReadOnly: true`) so ASP MCP can discover and list OPF tools without write privilege escalation.

![MCP Nebras Sequence](docs/diagrams/rendered/MCP_Nebras_Sequence_v4.svg)

![MCP Nebras Agentive Platform Flow](docs/diagrams/rendered/MCP_Nebras_Agentive_Platform_Flow_v4.svg)

![Model-Agnostic MCP Agent Communication](docs/diagrams/rendered/Model_Agnostic_MCP_Agent_Communication_v4.svg)

## Chapter 8: Strategic Analysis & AI Productivity
### Strategic SWOT Analysis
* **Strengths**: Absolute data sovereignty (local LLMs), high resilience (Temporal), and zero-trust security (Istio).
* **Weaknesses**: High initial CapEx for GPU infrastructure and HBM bandwidth requirements.
* **Opportunities**: Radical expansion of Open Banking capabilities without changing provider core code.
* **Threats**: "Configuration Drift" caused by autonomous scaling, and potential Prompt Injection bypasses.

### AI Productivity Tracking (DORA)
We utilize background telemetry (`Agent5Dora`) to track the exact ratio of Human-vs-AI code generation inline within the IDE, protecting senior engineers from review bottlenecks. See [AI Productivity Tracking](docs/ai_productivity_tracking_v4.md).

### Agent Economy And Investment Control
The platform now treats Agent-FTE execution as an economic control loop, not free-form automation. Prompt optimization is a replicated harness policy with deterministic fallback, model routing, budget gates, guardrails, memory telemetry, and Jira HITL escalation. See [Agent Economics](docs/agent_economics_v4.md) and [Architecture Quality Review](docs/architecture_quality_review_v4.md).

![Agent Economy Control Loop](docs/diagrams/rendered/Agent_Economy_Control_Loop_v4.svg)

### OF-J3 Corporate Payroll & Supplier Batch (MVP-3 / OPF-33)
Corporate payroll and supplier bulk batches (`OF-11`, `OF-14`, `OF-19`) expose `/open-banking/v3.1/bulk/**` and `/internal/sca/bulk/**` with server SHA-256 canonical file-hash auditing, Confirmation of Payee (`MATCH`/`CLOSE_MATCH`/`NO_MATCH` fail-closed blocking), dual distinct internal operator approval (`Authentication.getName()`), CAS batch execution, and item reconciliation.
- **Scale & Safety Controls (Layers 1–3):** Layer 1 caps `OPF_BULK_MAX_ITEMS` (default `50`, enforced in [BulkIoBudgetTest](identity-access/party-data-service/src/test/java/com/xbank/opf/party/infrastructure/journey/BulkIoBudgetTest.java)); Layer 2 nightly k6 volume/soak coverage for `OF-J3` alongside `OF-J1..J5` is tracked in Kaneo `OPF-37` + [MVP-3.manifest](regression/MVP-3.manifest); Layer 3 release safety pairs `OPF_BULK_ENABLED` (`503 BULK_FEATURE_DISABLED` kill switch) with staged canary rollout (`1% -> 10% -> 100%`) and automatic Helm/flag rollback (logged in [Gap To-Do List](docs/gap_todo_v4.md)).

### OF-J4 Insurance Comparison to Issuance (MVP-3 / OPF-33)
Consented insurance comparison, multi-LFI quoting, and policy issuance (`OF-15`, `OF-16`, `OF-21`) expose `/open-banking/v3.1/insurance/**` (`SCOPE_openfinance:insurance`, authorised `insurance` consent) and `/internal/sca/insurance/**` with AES-256-GCM JWE premium encryption via `Fapi2JarmAndJweService`, human-only quote acceptance blocking `TPP` and `AGENT_FTE` (`403`), CAS state transitions, and signed CloudEvents issuance webhooks.
- **Scale & Safety Controls (Layers 1–3):** Layer 1 caps `OPF_INSURANCE_MAX_ITEMS` (default `50`, enforced in [InsuranceIoBudgetTest](identity-access/party-data-service/src/test/java/com/xbank/opf/party/infrastructure/journey/InsuranceIoBudgetTest.java)); Layer 2 nightly k6 volume/soak coverage tracked in Kaneo `OPF-37` + [MVP-3.manifest](regression/MVP-3.manifest); Layer 3 pairs `OPF_INSURANCE_ENABLED` (`503 INSURANCE_FEATURE_DISABLED` kill switch) with `1% -> 10% -> 100%` canary rollout and automatic rollback (logged in [Gap To-Do List](docs/gap_todo_v4.md)).

### OF-J5 FX Remittance — Nebras v2.2 (MVP-3 / OPF-33)
Cross-border FX quoting, beneficiary onboarding, and remittance execution (`OF-17`, Nebras FX `v2.2`) expose `/open-banking/v3.1/fx/**` (`SCOPE_openfinance:fx`, authorised `fx` consent) and `/internal/sca/fx/remittances/{remittanceId}/hitl-approve` with server-enforced `OPF_FX_HITL_THRESHOLD_AMOUNT` (`50000.00` AED equiv) holding high-value transfers in `202 AWAITING_HITL` until human approval (`CUSTOMER`/`INTERNAL_OPERATOR` only, blocking `AGENT_FTE`/`TPP` `403`, optimistic CAS settlement).
- **Scale & Safety Controls (Layers 1–3):** Layer 1 caps `OPF_FX_MAX_ITEMS` (default `50`) and `OPF_FX_MAX_SINGLE_AMOUNT` (`250000.00`) in [FxIoBudgetTest](identity-access/party-data-service/src/test/java/com/xbank/opf/party/infrastructure/journey/FxIoBudgetTest.java); Layer 2 nightly k6 volume/soak coverage tracked in Kaneo `OPF-37` + [MVP-3.manifest](regression/MVP-3.manifest); Layer 3 pairs `OPF_FX_ENABLED` (`503 FX_FEATURE_DISABLED` kill switch) with `1% -> 10% -> 100%` canary rollout and automated rollback (logged in [Gap To-Do List](docs/gap_todo_v4.md)).
- **Al Tareq Conformance & Buddy-Testing Harness (`OPF-37` / `OPF-31`):** `GET /portal/sandbox/conformance` and executable CI suite [OfJ1ToJ5AlTareqConformanceSuiteTest](identity-access/party-data-service/src/test/java/com/xbank/opf/party/infrastructure/conformance/OfJ1ToJ5AlTareqConformanceSuiteTest.java) exercise all `OF-J1..J5` journeys end-to-end (`R2`, `v2.1`, `v2.2`) plus Layer 2 multi-iteration burst timing (`<= 2500ms`) under `@mvp|@mvp2|@mvp3`.
- **Signed TPP Webhooks & AsyncAPI 3.0 Notifications (`OPF-29` / `OF-21`):** `POST /open-banking/v3.1/webhooks/subscriptions`, `GET /open-banking/v3.1/webhooks/subscriptions`, `GET /open-banking/v3.1/webhooks/deliveries`, `POST /internal/sca/webhooks/dispatch`, `POST /internal/sca/webhooks/deliveries/{deliveryId}/retry`, and AsyncAPI 3.0 contract [opf-v4-webhook-notifications-asyncapi-3.0.yaml](docs/asyncapi/opf-v4-webhook-notifications-asyncapi-3.0.yaml) deliver HMAC-SHA256 signed CloudEvents with exponential retries, DLQ routing, and Scale Layers 1–3 (`OPF_WEBHOOK_MAX_ITEMS`, `OPF_WEBHOOK_MAX_RETRY_ATTEMPTS`, `OPF_WEBHOOK_ENABLED`).
- **Trust Framework Onboarding & Role-Scoped DCR (`OPF-27` / `OF-04`):** `POST /internal/sca/trust-framework/participants`, `POST /internal/sca/trust-framework/participants/{participantId}/revoke`, `GET /internal/sca/trust-framework/outbox`, `GET /souq/trust-framework/directory`, `POST /souq/trust-framework/dcr/register`, `POST /souq/trust-framework/dcr/{clientId}/authorize-check`, and AsyncAPI 3.0 contract [opf-v4-trust-framework-dcr-asyncapi-3.0.yaml](docs/asyncapi/opf-v4-trust-framework-dcr-asyncapi-3.0.yaml) enforce participant directory onboarding, Software Statement Assertion (SSA) validation, idempotent role-scoped DCR (`BDSP`, `BSIP`, `INSURANCE`), cross-role negative guards, and Scale Layers 1–3 (`OPF_DCR_MAX_ITEMS`, `OPF_DCR_ENABLED`).
- **Operational Dashboard & P1-23 CI Test Health (`OPF-36` / `OF-DASH-UI`):** `GET /portal/sandbox/dashboard/summary`, `GET /portal/sandbox/test-health`, `POST /internal/sca/dashboard/test-health`, and responsive UI [Dashboard.tsx](frontend-x-bank-souq/src/components/Dashboard.tsx) (`360px`..`1440px`, light/dark mode, WCAG 2.2 AA `aria-label`s) expose live consent volume/revocation rate, TPP onboarding funnel, payment telemetry, dispute count, API conformance status, and P1-23 test health behind Scale Layers 1–3 (`OPF_DASHBOARD_MAX_ITEMS`, `OPF_DASHBOARD_ENABLED`).
- **Release Conformance & Buddy-Testing Runner (`OPF-31` / `OF-24`):** `POST /portal/sandbox/conformance/run`, `GET /portal/sandbox/conformance/runs`, and spec-driven suite [Of24OpenApiReleaseConformanceTest](identity-access/party-data-service/src/test/java/com/xbank/opf/party/infrastructure/conformance/Of24OpenApiReleaseConformanceTest.java) execute release-matrix conformance (`R2`, `v2.1`, `v2.2`), OpenAPI 3.1 handler parity, and idempotent buddy runs behind Scale Layers 1–3 (`OPF_CONFORMANCE_MAX_ITEMS`, `OPF_CONFORMANCE_ENABLED`).

---

## Chapter 9: The Master Documentation Codex
For an exhaustive dive into specific architectural constraints, refer to the following `_v4` baseline documents:

| Document | Description | Link |
| :--- | :--- | :--- |
| **System Architecture** | Overarching Component Layout | [Link](docs/system_architecture_v4.md) |
| **Technology Architecture** | Concrete Stack & Infra Choices | [Link](docs/technology_architecture_v4.md) |
| **Data Architecture** | CQRS, Vector Cache, and Memory Banks | [Link](docs/data_architecture_v4.md) |
| **High-Level Design (HLD)** | Top-level system flows | [Link](docs/hld_document_v4.md) |
| **Low-Level Design (LLD)** | Component interactions & class structures | [Link](docs/lld_document_v4.md) |
| **API & AI Anatomy** | Endpoints, Webhooks & The Sandwich Pattern | [Link](docs/api_and_ai_anatomy_v4.md) |
| **Business Context** | CBUAE regulations and business alignment | [Link](docs/business_context_and_regulations_v4.md) |
| **Functional Requirements** | Implemented, target, and backlog functional requirements | [Link](docs/functional_requirements_v4.md) |
| **Non-Functional Requirements** | Security, resilience, observability, performance, maintainability, and governance requirements | [Link](docs/non_functional_requirements_v4.md) |
| **Use-Case Exception Paths** | Technical and business exception catalogue, domain playbooks, evidence fields, and negative-test implications | [Link](docs/use_case_exception_paths_v4.md) |
| **Deployment Plan** | OpenShift / Terraform execution strategy | [Link](docs/deployment_plan_v4.md) |
| **Architecture Review Board**| ARB Decisions & Derogations | [Link](docs/arb_document_v4.md) |
| **Change Advisory Board** | CAB Deployment Risks | [Link](docs/cab_document_v4.md) |
| **Gap To-Do List** | Prioritized implementation backlog | [Link](docs/gap_todo_v4.md) |
| **GitHub Delivery Board** | Operational epic board with priority, delivery wave, T-shirt size, Agent-FTE ownership, and production-readiness milestone | [Link](https://github.com/users/COPUR/projects/2) |
| **Delivery Standard** | TDD, documentation evidence, and PR governance | [Link](docs/delivery_standard_v4.md) |
| **Agent-FTE Workforce** | Agent1-Agent10 roles, learned skillset sources, and OPF operating model | [Link](docs/agent_fte_workforce_v4.md) |
| **Agent-FTE RACI Matrix** | Responsibility, accountability, consultation, and information flow for employed agents and project documents | [Link](docs/agent_fte_raci_matrix_v4.md) |
| **AI-Native Architecture Pillars Bible** | Canonical strategic AI-native architecture principles, workload constraints, cognitive security posture, model cascades, degradation, HITL, and economics direction | [Link](docs/ai-native-pillars.md) |
| **AI-Native MCP Agent Communication Bible** | Canonical runtime model-agnostic MCP, agent handoff, model routing, memory, HITL, evidence, and kill-switch communication contract | [Link](docs/ai-native.md) |
| **AI Security Control Plane** | Prompt injection, streaming DLP, context-poisoning, tool-policy, compliance, HITL, memory-write, and evidence control model | [Link](docs/diagrams/rendered/AI_Security_Control_Plane_v4.svg) |
| **Probabilistic-to-Deterministic Sandwich Model** | Deterministic admission, probabilistic reasoning, deterministic exit, validated contracts, memory controls, and evidence publication | [Link](docs/diagrams/rendered/Probabilistic_Deterministic_Sandwich_Model_v4.svg) |
| **Sandwich Runtime Sequence** | Runtime flow from MCP/Agent-FTE request through AI Security, model routing, sandwich exit, memory, evidence, fallback, and HITL | [Link](docs/diagrams/rendered/Probabilistic_Deterministic_Sandwich_Sequence_v4.svg) |
| **Agent Economics** | Agent-FTE token/cost planning, prompt optimization stance, ROI formulas, and FinOps controls | [Link](docs/agent_economics_v4.md) |
| **Architecture Quality Review** | 12-factor, clean code, hexagonal DDD, JVM resilience, and agent-economy fitness review | [Link](docs/architecture_quality_review_v4.md) |
| **Agentive SDLC Workflow** | Jira PRD/BRD to production workflow with Slack collaboration, Jira HITL approval, Confluence publication, TDD, DevSecOps, and memory updates | [Link](docs/agentive_sdlc_workflow_v4.md) |
| **W3C Traceability** | Cross-tool trace context and audit evidence chain for agentive delivery and runtime flows | [Link](docs/w3c_traceability_v4.md) |
| **Architecture Decision Registry** | ADR index for accepted OPF V4 delivery, traceability, and DevSecOps/HITL decisions | [Link](docs/architecture_decisions/README.md) |
| **BaaS Provider Integration System Design** | End-to-end integration of OPF controllers, IDAP, mediator, ACL, and BaaS provider APIs | [Link](docs/baas_provider_integration_system_design_v4.md) |
| **BaaS Provider Integration LLD** | Low-level hexagonal ports, adapters, request context, ACL mappings, and test gates | [Link](docs/baas_provider_integration_lld_v4.md) |
| **OPF ACL Tactical DDD Model** | Implemented account-query ACL slice with DDD records, ports/adapters, fallback, evidence, and 86% coverage gate | [Link](docs/diagrams/rendered/OPF_ACL_DDD_Tactical_Model_v4.svg) |
| **Versioned OpenAPI Contract** | Implemented API contract with platform and contract versioning | [Link](docs/api/opf-agentive-platform-v4-api-contract-v0.1.0-openapi-3.1.yaml) |
| **Observability Pack (OTel & Grafana)** | OTLP collector with PII header redaction and API Gateway / Outbox SLO dashboard | [OTel](observability/otel-collector-config.yaml) / [Grafana](observability/grafana-api-gateway-dashboard.json) |
| **Diagram Catalogue** | PlantUML source/render mapping and regeneration command | [Link](docs/diagrams/README.md) |
| **TOGAF ADM Cycle Review** | Preliminary + Phases A–H Assessment & Matrix | [Link](docs/togaf_adm_cycle_review_v4.md) |
| **Product Backlog (ADM)** | TOGAF ADM Mapped Epics `#1`–`#12` & Waves | [Link](BACKLOG.md) |
| **Prioritized TODOs** | Actionable Wave 1–3 Engineering Checklist | [Link](TODO.md) |

![TOGAF ADM Cycle](docs/diagrams/rendered/TOGAF_ADM_Cycle_v4.svg)

## Chapter 10: Executive Presentation Pack

The CEC / executive-to-HLD briefing pack is generated from the current V4 documentation, source, CI/CD workflow, and rendered diagram baseline:

| Artifact | Link |
| :--- | :--- |
| **CEC / HLD PowerPoint Deck** | [Link](outputs/opf_agentive_platform_v4_cec_hld_executive_deck.pptx) |
| **Presenter Script** | [Link](outputs/opf_agentive_platform_v4_cec_hld_presenter_script.md) |
| **Executive Summary** | [Link](outputs/opf_agentive_platform_v4_cec_hld_executive_summary.md) |
| **Technical Appendix** | [Link](outputs/opf_agentive_platform_v4_cec_hld_technical_appendix.md) |
| **Fixes And Validation Report** | [Link](outputs/opf_agentive_platform_v4_cec_hld_fixes_and_validation.md) |
| **Rendered Contact Sheet** | [Link](outputs/opf_agentive_platform_v4_cec_hld_executive_deck_contact_sheet.png) |
