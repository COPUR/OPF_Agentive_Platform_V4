# OPF_Agentive_Platform_V4 System Architecture

This document outlines the core architectural components of OPF_Agentive_Platform_V4. The goal is to convert BaaS provider capabilities into CBUAE Open Finance-compliant endpoints through a governed agentive interface, typed ACL boundaries, consent controls, and traceable evidence.

## System Architecture Overview

![C4 Container Diagram](diagrams/rendered/C4_Container_v4.svg)

## Frontend & Presentation Layer
- **Developer Portal (React/Vite)**: `frontend-x-bank-souq` provides the current dashboard, API catalogue, and TPP onboarding surface.
- **Presentation Layer Apps (Next.js shells)**: `presentation-layer/developer-portal` and `presentation-layer/internal-hitl-dashboard` are separate portal/HITL shells that need route ownership hardening before production use.

## Security & Access Management
- **Kong API Gateway (North-South)**: Banks extensively use Kong to manage Open Banking compliance (PSD2, CDR), handling strict mTLS, OAuth2/OIDC, and Consent Orchestration when dealing with external Third-Party Providers.
- **Kong Mesh / Kuma (East-West)**: Used internally to enforce Zero-Trust architectures. By enforcing mTLS between every single microservice pod and applying centralized OPA (Open Policy Agent) rules, they prevent lateral movement during breaches.
- **Kong AI Gateway**: Early adopters are utilizing it for Autonomous Guardrails (Prompt Injection protection, PII scrubbing) and Intelligent Routing (dynamically switching between OpenAI, Anthropic, or internal Llama models to manage costs and data privacy). This stateless gateway is integrated directly into the Kong Mesh.
- **Identity Resource Server Gates & FAPI 2.0 Sandbox**: The `identity-access/party-data-service` module enforces a stateless OAuth2 resource-server filter chain (issuer, audience, scope, identity family, expiry, client binding) paired with `DpopProofValidator` (RFC 9449 DPoP proof validation), `Fapi2JarmAndJweService` (RFC 7636 PKCE S256, JARM RS256 signed authorization responses, AES-256-GCM compact JWE), `ApiSunsetAndDeprecationFilter` (RFC 8594 `Deprecation`/`Sunset`/`Link` headers on `/v1/` routes plus `X-Request-ID` and W3C `traceparent`), and `DeveloperPortalSandboxController` (`/portal/sandbox/status`, `/portal/sandbox/tokens/simulate`, `/portal/sandbox/openapi` with RFC 9457 `ProblemDetail`).
- **Agent Identity Management (IAM)**: A strict **Hexagonal Architecture** separates Agent credentials. `AgentIdentityProviderPort` resolves `AgentIdentityProfile` data through a local `MockCorporateIdpAdapter` today, with production vault/IdP integration kept as an explicit adapter boundary.
- **AI Security (Context Protection)**: Incoming payloads are scanned by a brand-agnostic, pluggable **AI Guardrail** layer (adaptable to internal Security LLMs, Nvidia NeMo, or Lakera) to prevent **Context Poisoning** and prompt injection. This ensures malicious RAG payloads cannot manipulate Agent intents.

![AI Security Control Plane](diagrams/rendered/AI_Security_Control_Plane_v4.svg)

![Probabilistic to Deterministic Sandwich Model](diagrams/rendered/Probabilistic_Deterministic_Sandwich_Model_v4.svg)

## AI & Cognitive Agent-FTE Layer
![AI Cognitive Architecture](diagrams/rendered/AI_Cognitive_Architecture_v4.svg)

![AI-Native Bible Governance](diagrams/rendered/AI_Native_Bible_Governance_v4.svg)

- **Agent-FTE Models**: `AgentFteCatalog` now defines 10 employed Agent-FTE roles, from `AUTONOMOUS_INGESTION` through `BUSINESS_ARCHITECT`. Agents 6-10 add OPF microservice architecture, brand-agnostic DevSecOps, regulated data architecture, Open Finance SRE architecture, and business architecture. See [Agent-FTE Workforce](agent_fte_workforce_v4.md).
- **Scrum Ceremonies Automation**: Governed by Temporal workflows (`ScrumCeremoniesActivitiesImpl`), these agents execute daily standups, review PRDs, and update agile boards.
- **Skill Evolution**: The `SkillEvolutionWorkflow` tracks Agent task completions, automatically boosting their capability scores recursively (+86% TDD enforcement).
- **Agentive SDLC Workflow**: `SdlcArchitectureWorkflow` coordinates Jira PRD/BRD intake through Agent1-Agent10 outputs, Slack collaboration, Jira HITL approvals, Confluence publication, CI/CD evidence, and deployment memory/skill updates. See [OPF Agentive SDLC Workflow](agentive_sdlc_workflow_v4.md) and [OPF W3C Traceability](w3c_traceability_v4.md).
- **Agent Economics**: An `FteCostOptimizer` evaluates token costs and orchestrates real-time AI usage budgets to prevent runaway cloud expenses.
- **Deterministic Reuse / Semantic Cache Gate**: `SemanticCacheGate` runs after sanitizer and AI Security screening, before `AiModelClient`, and records HIT/MISS/STALE/BYPASS/WRITE telemetry while enforcing privacy scope, freshness, and no-cache side-effect behavior.
- **Probabilistic-to-Deterministic Sandwich**: `ProbabilisticToDeterministicSandwich` provides the baseline harness decision primitive for converting model confidence, schema validity, policy safety, PII safety, memory trust, and side-effect intent into accepted, degraded, or HITL-required outcomes.

## Orchestration & Event-Driven Event Ingestion Layers
- **Autonomous Kafka Ingestion**: OpenFinance webhooks pushed to the `cbuae.openfinance.events` topic are automatically trapped by `AgentIngestionKafkaListener` and dispatched directly to the `AUTONOMOUS_INGESTION` Agent without human oversight.

![Event Ingestion Flow](diagrams/rendered/Event_Ingestion_Sequence_v4.svg)

- **Mediator Layer (CQRS/Event Sourcing)**: Implements the hexagonal transactional outbox baseline (`PersistPaymentCommandUseCase`, `PaymentCommandService`, `PaymentCommand`, `OutboxEvent`, idempotency deduplication, retry/DLQ transitions, and `AgentWorkflowOrchestrator`) gated at 98.45% JaCoCo coverage. Live Kafka consumer retry/DLQ broker wiring and Temporal compensation paths remain part of the Wave 2 resilience backlog.
- **Observability Pack (OTel & Grafana)**: [`observability/otel-collector-config.yaml`](../observability/otel-collector-config.yaml) defines OTLP gRPC (`4317`) and HTTP (`4318`) pipelines with `attributes/pii_redact` (deleting `authorization` and `dpop`) to Tempo, Loki, and Prometheus (`:8889`), paired with [`observability/grafana-api-gateway-dashboard.json`](../observability/grafana-api-gateway-dashboard.json) tracking p95 route latency, RFC 9457 error rates, and Kafka outbox lag.
- **Storage Strategy**: Golden CDC source replicated to a Silver Copy to support CQRS for Read Services.

## Integration And Provider Boundaries
- **Anti-Corruption Layer (ACL)**: Spring Boot hexagonal boundary for typed BaaS provider ports, provider DTO mapping, circuit-breaker/resilience policy, silver-copy fallback, trace/epoch evidence, and Open Finance domain isolation. Implemented DDD slices cover both account queries (`ProviderAccountAclController`, `QueryProviderAccountUseCase`, `ProviderAccountQueryService`) and payment submissions (`ProviderPaymentAclController`, `SubmitProviderPaymentUseCase`, `ProviderPaymentService`, `BaaSProviderPaymentAdapter`) under an 86% JaCoCo gate.
- **BaaS Provider Integration**: The BaaS provider is the target provider system of record for account, loan, payment, customer entitlement, and risk capabilities. The integration design is documented in [BaaS Provider Integration System Design](baas_provider_integration_system_design_v4.md) and [BaaS Provider Integration LLD](baas_provider_integration_lld_v4.md).
- **Provider Core Systems**: Account, customer, loan, payment, entitlement, risk, and audit APIs remain behind the ACL and are never called directly by TPPs, agents, or presentation surfaces.
