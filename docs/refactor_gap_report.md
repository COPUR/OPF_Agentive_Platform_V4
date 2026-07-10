# OPF_Agentive_Platform_V4 Refactor Gap Report

Generated: 2026-07-02
Last refreshed: 2026-07-06 for deterministic semantic-cache gate implementation.

## Scope

This report analyzes the current work in the repository, with special attention to every Markdown and PlantUML source file. Compiled `.class` files were intentionally excluded from the review. Build output under `target/` and installed dependencies under `node_modules/` were not treated as source.

Note: this report reflects the V4 tree after the documentation rename, gap backlog, first-pass sanitizer implementation, and first executable-baseline refactor slice.

Reviewed source inventory from the original report, with targeted 2026-07-04 refresh notes:

- Markdown: Project documentation now includes the Agent-FTE workforce design note.
- PlantUML: 14 files; rendered SVGs were refreshed after the Agent-FTE diagram updates.
- Java source: The Agent-FTE slice includes the executable `AgentFteCatalog`, and `ai-patterns` now includes the semantic-cache gate, policy, ports, in-memory adapter, telemetry adapter, and harness integration.
- TypeScript/TSX source: 16 files across Vite, Next.js, and MCP surfaces.
- Infrastructure/config: Docker Compose, OpenShift YAML, Terraform, Kong, Nginx, and shell scripts.

Verification performed:

- `mvn test` passed at repository root across all six Java modules.
- `mvn test` passed in `cognitive-layer`: 15 tests.
- `mvn test` passed in `ai-patterns`: 46 tests.
- `mvn test` passed in `opf-nebras-java-sdk`: 9 tests.
- `mvn test` passed in `mediator-layer`, `anti-corruption-layer`, and `identity-access/party-data-service`, but those modules currently have no tests.
- `npm run build` passed in `frontend-x-bank-souq` after removing unused React default imports.
- `npm run build` passed in both Next.js apps, with Next.js root-inference warnings.
- `opf-nebras-mcp-server` was not build-verified because dependencies are not installed and the module has no local ignore for `node_modules`.

## Executive Summary

The repository contains a strong target-state architecture for an agentive Open Finance platform and several useful prototype slices: Temporal workflows, Agent-FTE orchestration, WebSocket dispatch, Kafka listeners, memory-bank interfaces, an SDK, an MCP server, frontends, and sandbox infrastructure.

The main issue is not lack of direction. The issue is that the documentation and diagrams present a production-grade, integrated platform, while the implementation remains a set of partial prototypes with mocked security, mocked banking execution, missing runtime beans, incomplete API coverage, and drift between frontend choices, infrastructure choices, and module boundaries.

The highest-priority refactor is to make the platform executable end to end in one known local mode. That requires an aggregator build, consistent Java/Spring versions, real Spring bean wiring for AI/Temporal clients, working frontend-to-backend routes, and an explicit boundary between demo mocks and production adapters.

## What Is Implemented

- `cognitive-layer` has Spring REST entry points, a first account-access use-case boundary, Temporal workflow interfaces, task orchestration records, an `Agent3Scoper`, a local LLM adapter, a simple circuit breaker, and tests for core behavior.
- `ai-patterns` has a 10-role `AgentFteCatalog`, Agent-FTE roles, onboarding, token-budget enforcement, memory-bank abstractions backed by MongoDB, WebSocket handling, Kafka ingestion/listener surfaces, first-pass AI data sanitization, deterministic semantic-cache gate with cache-key policy, embedding generation, privacy scoping, freshness checks, hit/miss telemetry, identity profiles, WebClient GitHub/Jira adapters, scrum workflows, SDLC workflows, and skill-evolution workflows.
- `opf-nebras-java-sdk` exposes salary-batch and car-lease request models, intent mapping, consent/tokenization helpers, and a workflow watcher.
- `opf-nebras-mcp-server` exposes three MCP tools: initiate consent, execute salary batch, and execute car lease.
- `frontend-x-bank-souq` is a Vite React portal with dashboard, API catalog, and TPP onboarding simulation.
- `presentation-layer/developer-portal` and `presentation-layer/internal-hitl-dashboard` are Next.js apps with polished pages and WebSocket chat surfaces.
- `identity-access/party-data-service` has domain-backed consent lifecycle controls, TPP admission risk/reviewer/evidence/audit handling, local and Keycloak IdP provisioning adapters, in-memory consent/TPP repositories behind ports, and a generic Mongo repository adapter that still needs typed document persistence.
- `mediator-layer` and `anti-corruption-layer` exist as skeletal Spring Boot modules.
- `infrastructure/sandbox` provides a Docker Compose-style local topology, Kong declarative config, and pgvector seed script.
- `infrastructure/openshift` provides namespace, storage, Temporal/Kafka, and Istio route manifests.
- `infrastructure/terraform` sketches AWS edge and cluster resources.

## Markdown File Analysis

| File | Purpose | Main finding |
| --- | --- | --- |
| `README.md` | Master architecture walkthrough | Good narrative, but describes Kong/Kong AI, kill switch, MCP, data sovereignty, and deployed modules as more complete than current code supports. |
| `docs/ai-native-pillars.md` | AI-native architecture pillars bible | Canonical strategic AI-native bible; paired with `docs/ai-native.md` for runtime MCP, harness, memory, HITL, traceability, and evidence acceptance criteria. |
| `docs/cab_document_v4.md` | CAB risk/rollback summary | Now aligns to Kong gateway and mixed React/Vite plus Next.js portal surfaces; GitOps rollback remains target-state rather than implemented CI/CD. |
| `docs/business_context_and_regulations_v4.md` | Business/regulatory context | Standardized on CBUAE Open Finance naming; agent compliance validation is documented but only partly modeled. |
| `docs/system_architecture_v4.md` | System architecture | Updated to distinguish the current React/Vite portal, Next.js shells, and remaining gateway/security/data hardening work. |
| `docs/agent-native-arch.md` | Technical requirements | Lists requirements for gateway, memory, WASM/gVisor, SPIFFE kill switch, and trust scoring; most are not implemented. |
| `docs/technology_architecture_v4.md` | Concrete stack | Updated to Java 17, current React/Vite portal, Next.js shells, Kong target, and explicit identity adapter boundaries. |
| `docs/data_architecture_v4.md` | Data topology | Documents memory banks, semantic-cache gate/store, Temporal state, CQRS, outbox, CDC, PII tokenization; application baseline now has an in-memory semantic-cache adapter and pgvector remains the production target. |
| `docs/ai_productivity_tracking_v4.md` | AI productivity metrics | Mostly aspirational; no repository-wide code attribution, IDE tracking, or DORA telemetry implementation found. |
| `docs/agent_fte_workforce_v4.md` | Agent workforce model | Captures the 10 employed agents, skill-source research, OPF microservice architecture factory, DevSecOps, SRE, data, business, and compliance operating model. |
| `docs/api_and_ai_anatomy_v4.md` | API and AI architecture | Now points to the versioned OpenAPI contract and distinguishes implemented AISP/consent/TPP endpoints from target PISP endpoints. |
| `docs/hld_document_v4.md` | High-level flows | Updated for `FetchAccountsUseCase`, `OpenFinanceWorkflowPort`, consent lifecycle, TPP provisioning, and planned PISP/outbox scope. |
| `docs/lld_document_v4.md` | Low-level interactions | Updated for the current component diagram and consent/TPP state machines while keeping payment saga as backlog. |
| `docs/arb_document_v4.md` | ARB decisions | Useful tech debt framing; needs updates for actual mocks, missing tests, and deployment drift. |
| `docs/nebras_mcp_integration_v4.md` | MCP guide | Now partially matches `opf-nebras-mcp-server`, but the MCP tools return local mock responses rather than calling backend workflows. |
| `docs/deployment_plan_v4.md` | Deployment plan | Mixes EKS/ROSA/OpenShift/local K3s. Current Terraform uses EKS resources while naming them ROSA. |
| `docs/nebras_sdk_migration_guide_v4.md` | SDK migration guide | Aligns with SDK classes but describes DPoP/OAuth/API calls as real; SDK currently generates mock tokens and fake intent IDs. |
| `docs/presentation_v4.md` | Marp deck | Good executive deck; inherits the same target-vs-implementation overstatement. |
| `docs/gap_todo_v4.md` | Prioritized gap backlog | Strongly aligned with the review findings. Correctly marks first-pass sanitizer, consent, TPP admission/provisioning, OpenAPI contract, and delivery-governance work as done while leaving persistence, security, API platform, resilience, and observability work open. |
| `docs/refactor_gap_report.md` | This generated report | Captures the current implementation/documentation gap analysis and phased refactor plan. |
| `frontend-x-bank-souq/README.md` | Developer portal README | Updated with OPF-specific role, commands, route ownership notes, and architecture references. |
| `presentation-layer/developer-portal/README.md` | Next.js portal shell README | Updated with OPF-specific shell role, commands, and route-governance caveats. |
| `presentation-layer/developer-portal/AGENTS.md` | Next.js agent notes | Useful warning, but no project-specific implementation guidance. |
| `presentation-layer/developer-portal/CLAUDE.md` | Pointer to AGENTS | Fine as indirection. |
| `presentation-layer/internal-hitl-dashboard/README.md` | HITL dashboard shell README | Updated with OPF-specific HITL role, Jira approval boundary, traceability, and architecture references. |
| `presentation-layer/internal-hitl-dashboard/AGENTS.md` | Next.js agent notes | Same as developer portal. |
| `presentation-layer/internal-hitl-dashboard/CLAUDE.md` | Pointer to AGENTS | Fine as indirection. |
| `ai-patterns/src/main/resources/scrum-business.md` | Business-to-code mapping | Reconciled with current `SdlcArchitectureWorkflow` and Agent-FTE role ownership. |

## PlantUML File Analysis

| File | Diagram intent | Main finding |
| --- | --- | --- |
| `docs/diagrams/c4_context_v4.puml` | External actors and platform context | Refactored to reflect TPPs, customers, HITL reviewers, MCP clients, Kong ingress, cognitive, identity, AI-pattern, mediator/ACL, IdP, and incumbent provider systems. |
| `docs/diagrams/c4_container_v4.puml` | Container architecture | Refactored to distinguish implemented containers, local/prod adapters, sandbox runtime services, and backlog items such as Mongo persistence and gateway hardening. |
| `docs/diagrams/c4_component_v4.puml` | Agentive backend components | Refactored around actual cognitive, identity, and AI-pattern components, including consent, TPP provisioning, workflow ports, local/Temporal adapters, and memory/economics components. |
| `docs/diagrams/sequence_diagram_v4.puml` | Account-access request path | Refactored to `GET /open-banking/v3.1/aisp/accounts`, consent validation, `FetchAccountsUseCase`, workflow port, and local/Temporal adapter boundaries. |
| `docs/diagrams/state_machine_v4.puml` | Consent and TPP lifecycles | Refactored from a generic saga into concrete consent and TPP admission state machines. |
| `docs/diagrams/ai_cognitive_architecture_v4.puml` | Cognitive agent architecture | Refactored to show Kong API/AI gateways, AI Security, `SemanticCacheGate`, `AiDataSanitizer`, `Agent3Scoper`, `FteHarnessCoordinator`, memory, economics, consent, TPP admission, and pgvector target. |
| `docs/diagrams/event_ingestion_sequence_v4.puml` | Kafka event-to-agent flow | Refactored to include sanitizer, memory, token budget, and audited event outcome. |
| `docs/diagrams/agent_identity_sequence_v4.puml` | Agent identity flow | Refactored to show `AgentIdentityProviderPort`, local mock adapter, memory, cost controls, tool ports, and production vault as a target boundary. |
| `docs/diagrams/tpp_admission_sequence_v4.puml` | TPP onboarding workflow | Refactored to align `/souq/tpps/apply` with internal `/internal/keycloak/provision`, reviewer decisions, evidence, audit, and local/Keycloak IdP adapters. |
| `docs/diagrams/developer_portal_architecture_v4.puml` | Portal runtime flow | Refactored to match current React/Vite screens, `/souq/tpps/apply`, internal provisioning, OpenAPI source, and MCP tool documentation. |
| `docs/diagrams/mcp_nebras_sequence_v4.puml` | MCP tool flow | Refactored to mark prototype fallback versus future gateway-backed SCA/PISP calls. |
| `docs/diagrams/nebras_sdk_class_v4.puml` | SDK class model | Refactored to remove the inaccurate `NebrasClient` token-service field and mark real HTTP/token injection as hardening work. |
| `docs/diagrams/nebras_sdk_sequence_v4.puml` | SDK runtime sequence | Refactored to distinguish current mock proof/token/intent behavior from future gateway/PISP integration. |
| `docs/diagrams/deployment_sandbox_v4.puml` | Sandbox topology | Refactored to split Docker Compose sandbox services from the smaller OpenShift manifest baseline. |

## Critical Gaps

### P0: Runtime wiring blockers

- `cognitive-layer` now has a local `LlmClient` and account-access use-case boundary, but it still needs a production LLM adapter and explicit Temporal worker registration for runtime workflows.
- `ai-patterns` now has a local `AiModelClient`, but production AI, Kafka, Mongo, and Temporal configuration remain open.

### P0: API and frontend contract drift

- Docs now distinguish implemented AISP account, SCA consent, TPP apply, and TPP provisioning endpoints from target PISP endpoints. Missing runtime coverage remains for balances, transactions, and PISP.
- `developer_portal_architecture_v4.puml` now uses `/souq/tpps/apply` and the internal provisioning route; SDK/MCP download/config endpoints remain out of the implemented backend scope.
- Next.js apps hardcode `ws://localhost:8080/ws/agent-fte`; no environment-driven base URL exists.
- HITL dashboard has an `Architecture` agent option that must map to a valid catalog role such as `OPF_MICROSERVICE_ARCHITECT`; sending a literal `ARCHITECTURE` role would still produce invalid role errors.
- The Vite portal now builds and its README documents the current OPF developer portal role.

### P0: Security controls are partially implemented, with gateway proofing still open

- DPoP validation is documented, but no server-side validation exists.
- OAuth/OIDC resource server gates now exist in party-data-service through `ApiSecurityConfig`, `OpenFinanceJwtAuthenticationConverter`, and `JwtClaimAuthorizationManager`. Tests cover issuer, audience, scopes, expiry, identity type, and client binding. Gateway-level Kong policies and DPoP proof validation remain open.
- `Agent3Scoper` and `AiDataSanitizer` now provide first-pass regex redaction, but they do not hash, tokenize, maintain a reconstruction map, or provide structured field classification for Open Finance payloads.
- Sanitizer naming is split across `Agent3Scoper`, `AiDataSanitizer`, and `DataSanitizerTest`; consolidate this into one domain concept and one production port.
- Kong `ai-prompt-guard` appears in sandbox config, but this is a mock plugin name/config unless a real plugin is installed in the Kong image.
- WASM/gVisor sandboxing, SPIFFE identity revocation, deterministic kill switch, OPA policy enforcement, and memory freeze are requirements only.

### P1: Data architecture gaps

- Application-level semantic-cache service path now exists through `SemanticCacheGate`, `SemanticCachePolicy`, `EmbeddingGeneratorPort`, `SemanticCacheStorePort`, and `SemanticCacheTelemetryPort`.
- The current executable cache store is in-memory with deterministic 64-dimensional embeddings; production still needs a durable `pgvector` adapter, production embedding provider decision, retention policy, and persisted trace/epoch telemetry.
- Transactional outbox, CDC publisher, payment state table, silver-copy read model, and saga persistence are not implemented.
- `PartyDataMongoRepository extends MongoRepository<Object, String>` without a typed document. This blocks meaningful indexing, validation, and consent/profile modeling.
- Memory bank persistence appends sanitized messages and stores FTE data, but has no retention policy, trust scoring, encryption, tenancy boundary, or structured poisoning filter before writes.

### P1: Integration and adapter gaps

- `WebClientGithubAdapter` and `WebClientJiraAdapter` build mock bearer tokens from identity fields instead of retrieving real Vault credentials.
- `MockCorporateIdpAdapter` and `AgentIdentitySeeder` are useful demos, but production identity provider boundaries are missing.
- The current provider compatibility adapter prints a placeholder XML string and returns `SUCCESS_200_OK`.
- `Mediator` service returns `AGENT_WORKFLOW_INITIATED_*` but does not persist commands, publish outbox events, or coordinate ACL.
- SDK client does not make HTTP calls, sign real DPoP JWTs, validate inputs, handle errors, or use `ApiTokenizationService`.
- MCP server returns mock tool responses and does not call the Nebras SDK or platform backend.

### P1: Infrastructure drift

- Terraform describes ROSA but declares `aws_eks_cluster` and `aws_eks_node_group` resources.
- OpenShift Kafka manifest references Zookeeper but does not deploy a Zookeeper service/deployment.
- OpenShift manifests do not deploy the Java services, frontends, MCP server, MongoDB, Kong, or Redis shown in diagrams.
- Sandbox credentials are hardcoded (`opfpassword`, Keycloak `admin/admin`, Mongo `root/password`).
- Temporal and semantic pgvector share the same Postgres service in sandbox, which is convenient but not a clean production topology.
- Next.js build warns that a higher-level `/Users/alicopur/package-lock.json` is selected as workspace root; set `turbopack.root` or fix lockfile layout.

### P2: Documentation consistency gaps

- Regulatory naming is standardized on CBUAE Open Finance for current architecture and deck materials.
- Gateway docs now consistently identify Kong as the target ingress, with WebSocket route ownership still a backlog item.
- Frontend docs now distinguish the current React/Vite portal from Next.js presentation shells.
- `scrum-business.md` now maps business intake and scrum governance to the current Agent-FTE workflow activities.
- Frontend README files now provide project-specific run/build/integration docs.
- Rendered SVGs are checked in alongside PlantUML sources; this is fine, but the repository should document how they are regenerated.

## Refactor Plan

### Phase 0: Stabilize the executable baseline

Goal: one local mode builds and starts predictably.

1. Root Maven aggregation is in place; next centralize Java, Spring Boot, Temporal, Kafka, test, and JaCoCo versions.
2. Decide Java target: either update code/POMs/docs to Java 21 or change docs to Java 17. Prefer Java 21 if virtual threads are a platform requirement.
3. Add Spring configuration for `WorkflowClient`, Temporal service stubs, task queue names, and worker registration.
4. Provide a local/mock `LlmClient` and `AiModelClient` profile so the apps can start in sandbox mode without external LLMs.
5. Change `OpenFinanceController` to inject `WorkflowClient` and start/execute a real workflow method instead of querying a non-started workflow.
6. Vite unused imports are fixed; keep `npm run build` in the verification checklist.
7. Add `turbopack.root` to both Next.js configs or normalize lockfiles so builds stop warning.

Definition of done:

- Root `mvn test` runs every backend module.
- Cognitive app starts with a local profile.
- Agent-FTE WebSocket endpoint can accept a prompt and return a deterministic mock response.
- All three frontend builds either pass or the unused/duplicative frontend is formally removed.

### Phase 1: Align API contracts and frontend flows

Goal: docs, diagrams, backend routes, and frontend calls agree.

1. Extend the versioned OpenAPI contract beyond the implemented AISP/consent/TPP endpoints to cover target PISP, WebSocket, SDK, and MCP integration surfaces.
2. Implement missing controller endpoints or update diagrams/docs to reflect the current reduced scope.
3. Replace hardcoded frontend URLs with environment variables.
4. Remove or consolidate duplicate portal surfaces: choose Vite `frontend-x-bank-souq`, Next.js `developer-portal`, or a clear split where each has a distinct owner and route.
5. Fix HITL agent role mapping by mapping the Architecture option to `OPF_MICROSERVICE_ARCHITECT` or renaming the option to one of the valid catalog roles.
6. Add controller tests that verify each documented route exists and returns the agreed response shape.

Definition of done:

- All documented routes have implementation or an explicit "future" marker.
- Developer portal TPP onboarding calls a real backend endpoint.
- HITL dashboard can select only valid `AgentFteRole` values.

### Phase 2: Replace security and identity mocks with ports

Goal: production controls are explicit ports with safe mock adapters.

1. Introduce a `GuardrailPort` and adapters for local mock guardrails, Kong/Kong plugin checks, or an external security model.
2. Consolidate `Agent3Scoper` and `AiDataSanitizer` into a real `DataSanitizer`/`PiiTokenizationService` port that hashes/tokenizes PII and stores a reconstruction map outside prompt context.
3. Add a `DpopValidator` for SDK/API proof verification and mirror identity-access scope rules at Kong.
4. Replace `MockCorporateIdpAdapter` with an interface-backed production adapter and keep the mock under a `local` profile.
5. Add `VaultCredentialProviderPort` and use it in GitHub/Jira adapters instead of constructing mock bearer tokens.
6. Add tests for prompt injection, stored context poisoning, unauthorized role access, and missing consent.

Definition of done:

- Mock security behavior is profile-scoped and clearly named.
- DPoP/OAuth failures produce explicit 401/403 responses.
- GitHub/Jira adapters never create credentials from identity metadata.

### Phase 3: Implement data and workflow backbone

Goal: CQRS, outbox, semantic cache, and workflows become real platform features.

1. Add typed Mongo documents for party profiles, consent records, TPP applications, and agent sessions.
2. Replace the local semantic-cache adapter with a production `pgvector` adapter, embedding dimensions/config, trust scoring, and persisted pre-write guardrails.
3. Implement payment command persistence and the transactional outbox in `mediator-layer`.
4. Add an outbox publisher or CDC integration and wire Kafka topics through config.
5. Implement ACL request/response models and a real REST/SOAP adapter boundary for BaaS provider systems.
6. Register Temporal workers for Open Finance, TPP admission, scrum ceremonies, SDLC architecture, and skill evolution.

Definition of done:

- A domestic-payment request moves through controller, Temporal, mediator outbox, Kafka, ACL adapter, and observable final state in local mode.
- A consent-revoked event reaches `AgentIngestionKafkaListener` and results in a deterministic memory/cache update.

### Phase 4: Make infrastructure match the product

Goal: local, OpenShift, and AWS deployment stories stop contradicting each other.

1. Choose a primary local sandbox mode: Docker Compose or OpenShift. Keep the other as secondary documentation.
2. Add deployments/services for all app modules represented in diagrams, or simplify diagrams.
3. Fix OpenShift Kafka by adding Zookeeper or moving to KRaft-compatible Kafka config.
4. Replace hardcoded credentials with Kubernetes secrets, local `.env.example`, and documented secret injection.
5. Decide whether Terraform should model EKS, ROSA, or both. Rename resources and docs accordingly.
6. Add a diagram regeneration script for PlantUML-to-SVG.

Definition of done:

- Local setup instructions boot all required backing services and at least one backend/frontend path.
- OpenShift manifests pass static validation and match the deployment diagram.
- Terraform plan describes what the docs claim it describes.

## Java Hexagonal Refactor Plan

This Java plan applies the repository hexagonal architecture guardrails to the OPF Java modules. The target shape is domain-first Java: pure domain models, input/output ports, application use cases, and infrastructure adapters at the edge.

### Java package standard

Each Spring service module should converge on this package shape:

```text
com.xbank.opf.<bounded-context>/
├── domain/
│   ├── model/
│   ├── event/
│   ├── service/
│   └── port/
│       ├── in/
│       └── out/
├── application/
│   ├── service/
│   ├── dto/
│   └── mapper/
└── infrastructure/
    └── adapter/
        ├── in/
        └── out/
```

Current modules already contain pieces of this, but the boundaries are inconsistent. `identity-access/party-data-service` and `anti-corruption-layer` are closest to the target. `cognitive-layer` and `ai-patterns` need the most boundary cleanup because controllers, Temporal clients, AI clients, workflow orchestration, memory access, and domain decisions are still mixed across layers.

### Java P0: Establish enforceable architecture rules

1. Add ArchUnit tests to every Java module.
2. Enforce that `domain..` does not depend on Spring, Temporal, Kafka, Mongo, WebClient, JPA, or servlet/web packages.
3. Enforce that controllers and listeners live under `infrastructure.adapter.in`.
4. Enforce that persistence, WebClient, Temporal, Kafka, LLM, and SDK calls live under `infrastructure.adapter.out`.
5. Enforce that application services implement `domain.port.in` use cases and depend only on `domain.port.out` output ports.
6. Add a root Maven profile that runs the architecture tests in CI.

### Java P0: Refactor `cognitive-layer`

1. Create input ports:
   - `FetchAccountsUseCase`
   - `StartTppAdmissionUseCase`
   - `OrchestrateRequirementsUseCase`
2. Move REST request handling into `infrastructure.adapter.in.web`.
3. Move Temporal client usage behind output ports:
   - `OpenFinanceWorkflowPort`
   - `TppAdmissionWorkflowPort`
4. Replace manual `WorkflowClient.newInstance(...)` in `OpenFinanceController` with constructor-injected use cases.
5. Make `OpenFinanceWorkflow.fetchAccountsIntent` a workflow method or move account fetching to a query model. Do not call a Temporal query method on a non-started workflow.
6. Move LLM access behind `RequirementParsingPort` or `LlmPort`, with local and production adapters.
7. Keep `RequirementDocument`, `StructuredTask`, token economics, and circuit-breaker policies domain/application-side, not web/Temporal-side.

Definition of done:

- `OpenFinanceController` has no Temporal imports.
- Temporal adapters are testable behind ports.
- Spring context starts in `local` profile with mock AI and mock Temporal adapters.
- Domain tests cover task orchestration and token-budget decisions without Spring.

### Java P0: Refactor `ai-patterns`

1. Split Agent-FTE use cases from infrastructure adapters:
   - `DispatchAgentTaskUseCase`
   - `OnboardAgentFteUseCase`
   - `EvaluateSkillEvolutionUseCase`
2. Move WebSocket and REST controllers to `infrastructure.adapter.in.web`.
3. Move Kafka listeners to `infrastructure.adapter.in.kafka`.
4. Move Mongo memory implementation to `infrastructure.adapter.out.persistence`.
5. Move WebClient GitHub/Jira adapters to `infrastructure.adapter.out.external`.
6. Move Temporal skill-evolution workflow calls behind `SkillEvolutionWorkflowPort`.
7. Promote `AiDataSanitizer` into a domain/application port:
   - `DataSanitizerPort`
   - `RegexDataSanitizerAdapter` for local/current behavior
   - future structured Open Finance sanitizer adapter
8. Replace `System.out` and `System.err` with structured logging and audit events.

Definition of done:

- `FteHarnessCoordinator` depends on ports/use cases, not direct Temporal or infrastructure clients.
- `ModelAgnosticHarness` depends on `AiModelPort`, `MemoryBankPort`, and `DataSanitizerPort`.
- Kafka and WebSocket paths sanitize payloads before model or memory access.
- Tests prove prompt/history/response sanitization and budget fallback without Mongo/Kafka/Temporal.

### Java P1: Refactor `identity-access/party-data-service`

1. Replace `MongoRepository<Object, String>` with typed persistence documents.
2. Add domain models:
   - `Consent`
   - `ConsentId`
   - `ConsentStatus`
   - `TppApplication`
   - `TppId`
   - `PartyProfile`
3. Add input ports:
   - `ManageConsentUseCase`
   - `ProvisionTppUseCase`
4. Add output ports:
   - `ConsentRepositoryPort`
   - `TppProvisioningPort`
   - `PartyDataRepositoryPort`
5. Keycloak provisioning behavior is now behind `IdpClientProvisioningPort` with a local adapter and a Keycloak adapter selected by `opf.idp.provider`.
6. Expiry, revocation, scope validation, and reviewer decisions are now modeled in domain/application code; next step is persistence and integration testing.

Definition of done:

- Consent state transitions are domain methods, not controller/service conditionals.
- Local provisioning is adapter-scoped and the Keycloak adapter is property-selected.
- Repository adapter tests verify domain-to-document mapping.

### Java P1: Refactor `mediator-layer`

1. Add domain models for payment commands, saga state, outbox events, and idempotency keys.
2. Add `StartAgentWorkflowUseCase` and `PersistPaymentCommandUseCase`.
3. Add output ports:
   - `PaymentCommandRepositoryPort`
   - `OutboxPublisherPort`
   - `CoreBankingExecutionPort`
4. Replace string-only workflow responses with typed command state.
5. Add transaction boundaries around command persistence and outbox insert.

Definition of done:

- A mediator command persists before any external publish.
- Outbox rows can be published/retried idempotently.
- Tests cover duplicate command handling and failure before publish.

### Java P1: Refactor `anti-corruption-layer`

1. Extend the typed ACL account-query pattern to remaining provider adapters so loan, payment, entitlement, and risk paths also use typed request/response models.
2. Add domain/output port models for core banking execution.
3. Keep SOAP/XML transformation inside `infrastructure.adapter.out.finacle`.
4. Add mappers for Open Finance command to BaaS provider request.
5. Add contract tests with sample XML payloads.

Definition of done:

- Domain/application code never builds XML strings.
- ACL adapter returns typed success/failure/error categories.
- Tests verify mapping and error behavior without live BaaS provider dependencies.

### Java P1: Refactor `opf-nebras-java-sdk`

1. Treat SDK as client-side hexagonal code even though it is not a Spring service.
2. Add ports for:
   - HTTP transport
   - token provider
   - DPoP signer
   - workflow polling
3. Make `NebrasClient` orchestrate ports instead of generating fake IDs.
4. Keep request objects as immutable domain/value types.
5. Add transport-level tests with a mock HTTP server.

Definition of done:

- SDK can execute against a mock server.
- DPoP and consent/tokenization behavior is injectable and testable.
- Fake IDs exist only in test/local adapters.

### Java P2: Clean-code and compliance enforcement

1. Add domain value objects instead of raw strings for identifiers, account IDs, consent IDs, TPP IDs, workflow IDs, and model/session IDs.
2. Add domain exceptions instead of generic `RuntimeException` or string status codes.
3. Add audit event ports for consent decisions, agent decisions, security decisions, and payment state changes.
4. Add health indicators for critical adapters: Temporal, Kafka, Mongo, pgvector/Postgres, and core banking ACL.
5. Add Micrometer business metrics for token usage, fallback count, consent state transitions, and outbox lag.
6. Add SpotBugs, OWASP dependency check, and Checkstyle after the package refactor settles.

## Suggested First Sprint

1. Root Maven aggregation is done; align Java/Spring versions next.
2. Add local mock `LlmClient`, `AiModelClient`, and `WorkflowClient` configuration.
3. Fix `OpenFinanceController` Temporal usage and add Spring context tests.
4. Vite TypeScript build errors are fixed.
5. Keep frontend README files aligned as portal route ownership and HITL integration mature.
6. Keep the versioned OpenAPI contract as the source of truth for endpoint naming before more code is written.

These six items would turn the repository from a strong architectural prototype into a runnable baseline. After that, the deeper security/data/infrastructure refactors can happen without everyone guessing which version of the platform is real.
