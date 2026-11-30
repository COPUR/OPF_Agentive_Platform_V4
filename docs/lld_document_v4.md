# Low-Level Design (LLD)
**Project:** OPF_Agentive_Platform_V4

## 1. Component Interactions
![Component Diagram](diagrams/rendered/C4_Component_v4.svg)

> **Deep Dive:** For an exhaustive breakdown of the specific Open Finance API Endpoints, Webhook configurations, and the Tripartite AI Architecture (Harness + Cognitive + Model) powering these interactions, please refer to the [API Definitions & AI Anatomy](api_and_ai_anatomy_v4.md) documentation.

The paired AI-native bibles are mandatory LLD constraints: [AI-Native Architecture Pillars Bible](ai-native-pillars.md) governs strategic AI-native fit, and [AI-Native MCP Agent Communication Bible](ai-native.md) governs runtime envelopes, model routing, memory boundaries, HITL gates, traceability, epoch evidence, and kill-switch behavior.

## 2. Low-Level Agentive Flow (Harness & Economics)
The following describes the exact routing paths for the AI components:
- **`AgentFteCatalog`**: Defines the 10 employed Agent-FTEs, including role number, display name, default skill, system prompt, seeded identity, RBAC roles, skill-source links, responsibilities, and collaborators.
- **`FteHarnessCoordinator`**: Acts as the central traffic controller. Receives prompts via `AgentFteWebSocketHandler` or `AgentIngestionKafkaListener`.
- **`FteCostOptimizer`**: Before execution, the Coordinator delegates to the Optimizer to assert budget constraints using `AgentFteData`.
- **Prompt Optimization Policy Target**: Prompt compression, context ranking, cache routing, and model-tier selection should be implemented as a stateless replicated harness/gateway policy. It must not become a central synchronous LLM provider.
- **`ModelAgnosticHarness`**: The model-agnostic execution boundary. It sanitizes history and prompts, calls `SemanticCacheGate` before model routing, invokes `AiModelClient` only on miss/stale/bypass, applies the sandwich exit decision, persists sanitized memory, and sends accepted responses back to the cache gate as write-back candidates.
- **`SemanticCacheGate`**: First-class deterministic reuse path between AI Security and model routing. It composes `SemanticCachePolicy`, `EmbeddingGeneratorPort`, `SemanticCacheStorePort`, and `SemanticCacheTelemetryPort` to enforce cache-key policy, embedding generation, privacy scoping, freshness checks, hit/miss/stale telemetry, and write rejection for fallback/HITL outputs.
- **`SemanticCachePolicy`**: Uses route, privacy scope, privacy partition, normalized intent, and SHA-256 key hash. Prompts with tokenized regulated data are session-private; side-effect intents are blocked from cache reuse.
- **`DeterministicEmbeddingGenerator`**: Local 64-dimensional deterministic embedding baseline for tests and local mode. Production may replace the port with an approved embedding provider without changing the harness contract.
- **`SemanticCacheStorePort`**: Current adapter is `InMemorySemanticCacheStore`; the production target is a `pgvector` adapter using the same port.
- **`ProbabilisticToDeterministicSandwich`**: Deterministic exit primitive used by `ModelAgnosticHarness` after inference and sanitization. It converts model confidence, schema validity, policy safety, PII safety, memory trust, and side-effect intent into `ACCEPTED`, `DEGRADED_TO_DETERMINISTIC_RULE`, or `HITL_REQUIRED` before responses are returned or persisted.
- **`12-Factor WebClient Ports`**: The Harness translates intent into programmatic actions via strictly decoupled Hexagonal outbound ports (`WebClientGithubAdapter`, `WebClientJiraAdapter`), loaded via Spring `@Value` configs.

Agents 6-10 extend the workflow beyond Scrum/telemetry into OPF delivery automation: Agent6 generates OPF microservice HLD/LLD, Agent7 derives DevSecOps controls, Agent8 owns data lifecycle requirements, Agent9 performs SRE sizing and reliability review, and Agent10 maps business capabilities to executable epics.

![AI-Native Bible Governance](diagrams/rendered/AI_Native_Bible_Governance_v4.svg)

![Agent Economy Control Loop](diagrams/rendered/Agent_Economy_Control_Loop_v4.svg)

![Agent-FTE Component Demand Timing](diagrams/rendered/Agent_FTE_Component_Demand_Timing_v4.svg)

![Semantic Cache Gate Component](diagrams/rendered/Semantic_Cache_Gate_Component_v4.svg)

![Semantic Cache Route Sequence](diagrams/rendered/Semantic_Cache_Route_Sequence_v4.svg)

![Probabilistic to Deterministic Sandwich Sequence](diagrams/rendered/Probabilistic_Deterministic_Sandwich_Sequence_v4.svg)

![Sequence Diagram](diagrams/rendered/Sequence_Diagram_v4.svg)

## 2.1 Agentive SDLC Workflow LLD
`SdlcArchitectureWorkflow` now coordinates the full PRD/BRD-to-production delivery line. `SdlcArchitectureActivities` exposes durable activity boundaries for sanitized Jira intake, W3C traceability, business architecture, topology, OPF microservice HLD/LLD, data architecture, SRE review, DevSecOps design, compliance validation, ADR generation, TDD hexagonal implementation planning, Slack collaboration, Jira HITL approvals, Confluence publication, and deployment memory/skill updates.

The workflow is covered by `SdlcArchitectureWorkflowImplTest`, while `SdlcArchitectureActivitiesImplTest` verifies each activity routes to the intended Agent-FTE role. The design is captured in [OPF Agentive SDLC Workflow](agentive_sdlc_workflow_v4.md), [OPF W3C Traceability](w3c_traceability_v4.md), and [Architecture Decision Registry](architecture_decisions/README.md).

![Agent Roles Across ADM And SDLC Cycles](diagrams/rendered/Agent_SDLC_ADM_Role_Sequence_v4.svg)

## 2.2 BaaS Provider Integration LLD
The BaaS provider integration LLD is captured separately in [BaaS Provider Integration LLD](baas_provider_integration_lld_v4.md). It defines OPF primary ports, BaaS provider ACL secondary ports, `OpenFinanceRequestContext`, consent-bound resource reads, mediator/outbox-backed payment submission, error mapping, and CI/CD test gates.

The implemented ACL account-query slice now follows the DDD/hexagonal pattern: `ProviderAccountAclController` maps internal headers to `ProviderAccountQueryCommand`; `ProviderAccountQueryService` implements `QueryProviderAccountUseCase`; `BaaSProviderAccountPort`, `SilverCopyAccountPort`, and `AclAuditPort` isolate provider calls, fallback projections, and evidence; `AclResilienceProperties` externalizes silver-copy fallback behavior and provider timeout. Business exceptions fail closed. Technical exceptions can use a fresh silver copy or return unavailable with evidence.

![ACL Provider C4 Component](diagrams/rendered/OPF_ACL_Provider_C4_Component_v4.svg)

![OPF ACL Tactical DDD Model](diagrams/rendered/OPF_ACL_DDD_Tactical_Model_v4.svg)

## 3. State Management
The current executable state model covers SCA consent and TPP admission. Payment saga/outbox states remain part of the mediator hardening backlog.
![Consent and TPP State Machines](diagrams/rendered/State_Machine_v4.svg)

## 4. Identity-Access Security, FAPI 2.0 & Sandbox Components
- `ApiSecurityConfig`: stateless Spring Security filter chain for `/internal/sca/**`, `/internal/keycloak/provision`, `/souq/tpps/**`, and `/open-banking/v3.1/aisp/accounts`.
- `OpenFinanceJwtAuthenticationConverter`: maps OAuth scopes, roles, and `opf_identity_type`/`identity_type`/`client_type` claims into authorities.
- `JwtClaimAuthorizationManager`: denies requests unless issuer, audience, required scope, allowed identity type, expiry, and client binding are all present and valid.
- `JwtDecoder`: uses the configured Spring `jwk-set-uri` or `issuer-uri`; without either setting the decoder fails closed instead of accepting unsigned/local tokens.
- `DpopProofValidator`: validates RFC 9449 DPoP proof JWT headers/claims (`typ=dpop+jwt`, `alg`, `jwk`, `htm`, `htu`, `iat`, `jti`, `ath`, `jkt`).
- `Fapi2JarmAndJweService`: implements RFC 7636 PKCE S256 challenge/verifier validation, JARM `RS256` (`oauth-authz-resp+jwt`) signing/verification, and compact AES-256-GCM JWE encryption/decryption.
- `ApiSunsetAndDeprecationFilter`: injects `X-Request-ID` and W3C `traceparent` headers on every response and emits RFC 8594 `Deprecation: true`, `Sunset`, and `Link` headers on `/v1/` routes.
- `DeveloperPortalSandboxController`: exposes `/portal/sandbox/status`, `/portal/sandbox/tokens/simulate`, and `/portal/sandbox/openapi` with RFC 9457 `ProblemDetail` error payloads.

## 5. Database Schema (Silver Copy)
- `party_data`: Typed MongoDB documents (`PartyProfileDocument`, `ConsentDocument`, `TppApplicationDocument` with `@Document`/`@Indexed`) and conditional Mongo adapters (`MongoConsentRepositoryAdapter`, `MongoTppApplicationRepositoryAdapter` under `opf.persistence.mode=mongodb`) sit behind hexagonal ports alongside in-memory defaults for local tests.
- `transaction_outbox`: Hexagonal `mediator-layer` domain/port model (`PaymentCommand`, `OutboxEvent`, `PaymentCommandService`, idempotency deduplication, retry/DLQ transitions) backed by repository and publisher ports.
- `semantic_cache_entries`: Production-target `pgvector` table for semantic cache entries with route, privacy scope, privacy partition, normalized intent, key hash, role/content, embedding, created/expires timestamps, and trace ID. The current executable baseline uses the `SemanticCacheStorePort` with `InMemorySemanticCacheStore`.

![OPF Data Memory Lifecycle](diagrams/rendered/OPF_Data_Memory_Lifecycle_v4.svg)
