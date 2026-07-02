# OPF Agentive Platform V3 Refactor Gap Report

Generated: 2026-07-02

## Scope

This report analyzes the current work in the repository, with special attention to every Markdown and PlantUML source file. Compiled `.class` files were intentionally excluded from the review. Build output under `target/` and installed dependencies under `node_modules/` were not treated as source.

Note: this report reflects the V3 tree after the documentation rename, gap backlog, and first-pass sanitizer implementation.

Reviewed source inventory:

- Markdown: 27 files currently, including this generated report; 26 project/source Markdown files excluding this report.
- PlantUML: 14 files, 599 lines.
- Java source: 104 files.
- TypeScript/TSX source: 16 files across Vite, Next.js, and MCP surfaces.
- Infrastructure/config: Docker Compose, OpenShift YAML, Terraform, Kong, Nginx, and shell scripts.

Verification performed:

- `mvn test` passed in `cognitive-layer`: 12 tests.
- `mvn test` passed in `ai-patterns`: 27 tests.
- `mvn test` passed in `opf-nebras-java-sdk`: 9 tests.
- `mvn test` passed in `mediator-layer`, `anti-corruption-layer`, and `identity-access/party-data-service`, but those modules currently have no tests.
- `npm run build` passed in both Next.js apps, with Next.js root-inference warnings.
- `npm run build` failed in `frontend-x-bank-souq` because strict TypeScript flags unused `React` imports in four components.
- `opf-nebras-mcp-server` was not build-verified because dependencies are not installed and the module has no local ignore for `node_modules`.

## Executive Summary

The repository contains a strong target-state architecture for an agentive Open Finance platform and several useful prototype slices: Temporal workflows, Agent-FTE orchestration, WebSocket dispatch, Kafka listeners, memory-bank interfaces, an SDK, an MCP server, frontends, and sandbox infrastructure.

The main issue is not lack of direction. The issue is that the documentation and diagrams present a production-grade, integrated platform, while the implementation remains a set of partial prototypes with mocked security, mocked banking execution, missing runtime beans, incomplete API coverage, and drift between frontend choices, infrastructure choices, and module boundaries.

The highest-priority refactor is to make the platform executable end to end in one known local mode. That requires an aggregator build, consistent Java/Spring versions, real Spring bean wiring for AI/Temporal clients, working frontend-to-backend routes, and an explicit boundary between demo mocks and production adapters.

## What Is Implemented

- `cognitive-layer` has Spring REST entry points, Temporal workflow interfaces, task orchestration records, an `Agent3Scoper`, a simple circuit breaker, and tests for core behavior.
- `ai-patterns` has Agent-FTE roles, onboarding, token-budget enforcement, memory-bank abstractions backed by MongoDB, WebSocket handling, Kafka ingestion/listener surfaces, first-pass AI data sanitization, identity profiles, WebClient GitHub/Jira adapters, scrum workflows, SDLC workflows, and skill-evolution workflows.
- `opf-nebras-java-sdk` exposes salary-batch and car-lease request models, intent mapping, consent/tokenization helpers, and a workflow watcher.
- `opf-nebras-mcp-server` exposes three MCP tools: initiate consent, execute salary batch, and execute car lease.
- `frontend-x-bank-souq` is a Vite React portal with dashboard, API catalog, and TPP onboarding simulation.
- `presentation-layer/developer-portal` and `presentation-layer/internal-hitl-dashboard` are Next.js apps with polished pages and WebSocket chat surfaces.
- `identity-access/party-data-service` has mock consent and Keycloak provisioning controllers plus a generic Mongo repository adapter.
- `mediator-layer` and `anti-corruption-layer` exist as skeletal Spring Boot modules.
- `infrastructure/sandbox` provides a Docker Compose-style local topology, Kong declarative config, and pgvector seed script.
- `infrastructure/openshift` provides namespace, storage, Temporal/Kafka, and Istio route manifests.
- `infrastructure/terraform` sketches AWS edge and cluster resources.

## Markdown File Analysis

| File | Purpose | Main finding |
| --- | --- | --- |
| `README.md` | Master architecture walkthrough | Good narrative, but describes Kong/Kong AI, kill switch, MCP, data sovereignty, and deployed modules as more complete than current code supports. |
| `docs/ai-native-pillars.md` | AI-native manifesto | Strategic, useful context; not linked to implementable acceptance criteria. |
| `docs/cab_document_v3.md` | CAB risk/rollback summary | Mentions Spring Cloud Gateway, Next.js reconnect, and GitOps rollback; these are not fully represented in code/IaC. |
| `docs/business_context_and_regulations_v3.md` | Business/regulatory context | Uses both CBUAE and OPF language; agent compliance validation is documented but only partly modeled. |
| `docs/system_architecture_v3.md` | System architecture | Strong target-state summary; frontend says Next.js while `frontend-x-bank-souq` is Vite, and several gateway/security/data components are missing. |
| `docs/agent-native-arch.md` | Technical requirements | Lists requirements for gateway, memory, WASM/gVisor, SPIFFE kill switch, and trust scoring; most are not implemented. |
| `docs/technology_architecture_v3.md` | Concrete stack | Says Java 21 virtual threads and React 19/Next.js; Maven modules target Java 17 and there are three frontend surfaces. |
| `docs/data_architecture_v3.md` | Data topology | Documents memory banks, pgvector cache, Temporal state, CQRS, outbox, CDC, PII tokenization; only memory-bank prototype and sandbox seed exist. |
| `docs/ai_productivity_tracking_v3.md` | AI productivity metrics | Mostly aspirational; no repository-wide code attribution, IDE tracking, or DORA telemetry implementation found. |
| `docs/api_and_ai_anatomy_v3.md` | API and AI architecture | Lists AISP/PISP endpoints; code implements only `GET /open-banking/v3.1/aisp/accounts` and a TPP apply mock. |
| `docs/hld_document_v3.md` | High-level flows | Captures target workflows; payment initiation, consent generation, and outbox flow are not implemented end to end. |
| `docs/lld_document_v3.md` | Low-level interactions | Matches `ai-patterns` class names well, but overstates exactness of Mongo/Temporal/ports wiring. |
| `docs/arb_document_v3.md` | ARB decisions | Useful tech debt framing; needs updates for actual mocks, missing tests, and deployment drift. |
| `docs/nebras_mcp_integration_v3.md` | MCP guide | Now partially matches `opf-nebras-mcp-server`, but the MCP tools return local mock responses rather than calling backend workflows. |
| `docs/deployment_plan_v3.md` | Deployment plan | Mixes EKS/ROSA/OpenShift/local K3s. Current Terraform uses EKS resources while naming them ROSA. |
| `docs/nebras_sdk_migration_guide_v3.md` | SDK migration guide | Aligns with SDK classes but describes DPoP/OAuth/API calls as real; SDK currently generates mock tokens and fake intent IDs. |
| `docs/presentation_v3.md` | Marp deck | Good executive deck; inherits the same target-vs-implementation overstatement. |
| `docs/gap_todo_v3.md` | Prioritized gap backlog | Strongly aligned with the review findings. Correctly marks first-pass sanitizer work as done and leaves security, consent, API platform, resilience, observability, and governance work open. |
| `docs/refactor_gap_report.md` | This generated report | Captures the current implementation/documentation gap analysis and phased refactor plan. |
| `frontend-x-bank-souq/README.md` | Vite template README | Still generic Vite scaffold text; does not document the actual portal. |
| `presentation-layer/developer-portal/README.md` | Next.js scaffold README | Generic scaffold text, not project documentation. |
| `presentation-layer/developer-portal/AGENTS.md` | Next.js agent notes | Useful warning, but no project-specific implementation guidance. |
| `presentation-layer/developer-portal/CLAUDE.md` | Pointer to AGENTS | Fine as indirection. |
| `presentation-layer/internal-hitl-dashboard/README.md` | Next.js scaffold README | Generic scaffold text, not project documentation. |
| `presentation-layer/internal-hitl-dashboard/AGENTS.md` | Next.js agent notes | Same as developer portal. |
| `presentation-layer/internal-hitl-dashboard/CLAUDE.md` | Pointer to AGENTS | Fine as indirection. |
| `ai-patterns/src/main/resources/scrum-business.md` | Business-to-code mapping | References old/nonexistent `com/xbank/harness/...` paths; should be reconciled with current `com/xbank/opf/patterns/...`. |

## PlantUML File Analysis

| File | Diagram intent | Main finding |
| --- | --- | --- |
| `docs/diagrams/c4_context_v3.puml` | External actors and platform context | Good high-level scope; references HITL Next.js, Vault, Finacle, Jira/GitHub, and Kafka, many only mocked or skeletal. |
| `docs/diagrams/c4_container_v3.puml` | Container architecture | Documents Kong/Kong AI/Mesh/guardrails/CQRS/ACL; current code has partial Spring modules and Kong sandbox config only. |
| `docs/diagrams/c4_component_v3.puml` | Agentive backend components | Closely maps to `ai-patterns`, but `StandaloneAIGateway` and `AIGuardrailInterceptor` are absent. |
| `docs/diagrams/sequence_diagram_v3.puml` | Account-limits request path | Shows DPoP, context poisoning scan, mediator saga, ACL XML transform; only a mocked account fetch exists. |
| `docs/diagrams/state_machine_v3.puml` | Saga lifecycle | Clean but generic. No code-level saga/outbox entity implements these states. |
| `docs/diagrams/ai_cognitive_architecture_v3.puml` | Cognitive agent architecture | Reflects Agent-FTE direction. Contains typo `Dedicts`; memory says Redis/Vector while code uses MongoDB. |
| `docs/diagrams/event_ingestion_sequence_v3.puml` | Kafka event-to-agent flow | Best-aligned diagram; `AgentIngestionKafkaListener`, coordinator, optimizer, harness, and memory bank exist, but semantic-cache write is not implemented. |
| `docs/diagrams/agent_identity_sequence_v3.puml` | Agent identity/vault flow | Mock IDP exists, but real Vault/HashVault credential fetch does not. |
| `docs/diagrams/tpp_admission_sequence_v3.puml` | TPP onboarding workflow | Temporal workflow exists, but controller does not start it and Keycloak provisioning remains mock. Gateway names drift from Kong/Spring. |
| `docs/diagrams/developer_portal_architecture_v3.puml` | Portal runtime flow | Endpoint mismatch: diagram uses `/api/tpp/onboard`, `/sdk/java`, `/mcp/config`; current backend does not implement these. |
| `docs/diagrams/mcp_nebras_sequence_v3.puml` | MCP tool flow | Tool list matches MCP server, but backend gateway invocation is not implemented. |
| `docs/diagrams/nebras_sdk_class_v3.puml` | SDK class model | Closely matches SDK classes. Diagram implies `ApiTokenizationService` use inside `NebrasClient`; current client has no field and does not use it. |
| `docs/diagrams/nebras_sdk_sequence_v3.puml` | SDK runtime sequence | Describes real DPoP/API polling; current SDK only prints and returns mock IDs. |
| `docs/diagrams/deployment_sandbox_v3.puml` | Sandbox topology | Richer than manifests: diagrams show MCP/portal/Kong mesh pods, but OpenShift manifests deploy only storage, Keycloak, Temporal, Kafka, and one route. |

## Critical Gaps

### P0: Runtime wiring blockers

- `cognitive-layer` has no concrete `LlmClient` bean. `HarnessOrchestrator` and `AgentExecutionActivityImpl` require it, so a real Spring context will fail unless a bean is supplied externally.
- `OpenFinanceController` constructs `WorkflowClient` in a no-arg constructor and swallows failures. If Temporal setup fails, `workflowClient` can be null.
- `OpenFinanceController.getAccounts` calls `fetchAccountsIntent`, which is annotated as a Temporal `@QueryMethod`, on a new workflow stub that has not been started. This is likely wrong for runtime behavior.
- `ai-patterns` requires `AiModelClient`, `WorkflowClient`, `KafkaTemplate`, `MongoTemplate`, and Temporal worker registration, but does not provide an executable application or module-level auto-configuration.
- There is no root Maven aggregator, despite the README presenting the repository as a coherent multi-module backend.

### P0: API and frontend contract drift

- Docs list AISP/PISP endpoints for accounts, balances, transactions, payment consents, and domestic payments. Code implements only accounts and a TPP apply mock.
- `developer_portal_architecture_v3.puml` uses `/api/tpp/onboard`, `/sdk/java`, and `/mcp/config`; current backend has `/souq/tpps/apply` and no SDK/MCP config endpoints.
- Next.js apps hardcode `ws://localhost:8080/ws/agent-fte`; no environment-driven base URL exists.
- HITL dashboard has an `Architecture` agent option, but `AgentFteRole` does not define `ARCHITECTURE`; this will produce invalid role errors.
- The Vite portal fails production build due unused `React` imports in `ApiCatalog.tsx`, `Dashboard.tsx`, `Sidebar.tsx`, and `TppOnboarding.tsx`.

### P0: Security controls are mostly documented, not implemented

- DPoP validation is documented, but no server-side validation exists.
- OAuth/OIDC resource server dependencies exist in party-data-service, but controllers do not enforce scopes/roles.
- `Agent3Scoper` and `AiDataSanitizer` now provide first-pass regex redaction, but they do not hash, tokenize, maintain a reconstruction map, or provide structured field classification for Open Finance payloads.
- Sanitizer naming is split across `Agent3Scoper`, `AiDataSanitizer`, and `DataSanitizerTest`; consolidate this into one domain concept and one production port.
- Kong `ai-prompt-guard` appears in sandbox config, but this is a mock plugin name/config unless a real plugin is installed in the Kong image.
- WASM/gVisor sandboxing, SPIFFE identity revocation, deterministic kill switch, OPA policy enforcement, and memory freeze are requirements only.

### P1: Data architecture gaps

- pgvector exists only in sandbox infrastructure and seed script; there is no application semantic-cache repository/service.
- The semantic cache uses mock 3-dimensional vectors, while docs imply production embeddings.
- Transactional outbox, CDC publisher, payment state table, silver-copy read model, and saga persistence are not implemented.
- `PartyDataMongoRepository extends MongoRepository<Object, String>` without a typed document. This blocks meaningful indexing, validation, and consent/profile modeling.
- Memory bank persistence appends sanitized messages and stores FTE data, but has no retention policy, trust scoring, encryption, tenancy boundary, or structured poisoning filter before writes.

### P1: Integration and adapter gaps

- `WebClientGithubAdapter` and `WebClientJiraAdapter` build mock bearer tokens from identity fields instead of retrieving real Vault credentials.
- `MockCorporateIdpAdapter` and `AgentIdentitySeeder` are useful demos, but production identity provider boundaries are missing.
- `FinacleAdapter` prints a placeholder XML string and returns `SUCCESS_200_OK`.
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

- The docs alternate between `UAECB`, `CBUAE`, and `OPF CBUAE`; pick one canonical regulatory naming convention.
- Some docs say Spring Cloud Gateway while others say Kong API Gateway/Kong AI Gateway.
- Some docs say Next.js portals while the repo also has a Vite portal.
- `scrum-business.md` points to nonexistent legacy paths.
- Several scaffold READMEs should be replaced with project-specific run/build/integration docs.
- Rendered SVGs are checked in alongside PlantUML sources; this is fine, but the repository should document how they are regenerated.

## Refactor Plan

### Phase 0: Stabilize the executable baseline

Goal: one local mode builds and starts predictably.

1. Add a root parent `pom.xml` that aggregates all Maven modules and centralizes Java, Spring Boot, Temporal, Kafka, test, and JaCoCo versions.
2. Decide Java target: either update code/POMs/docs to Java 21 or change docs to Java 17. Prefer Java 21 if virtual threads are a platform requirement.
3. Add Spring configuration for `WorkflowClient`, Temporal service stubs, task queue names, and worker registration.
4. Provide a local/mock `LlmClient` and `AiModelClient` profile so the apps can start in sandbox mode without external LLMs.
5. Change `OpenFinanceController` to inject `WorkflowClient` and start/execute a real workflow method instead of querying a non-started workflow.
6. Fix Vite unused imports and add `npm run build` to the verification checklist.
7. Add `turbopack.root` to both Next.js configs or normalize lockfiles so builds stop warning.

Definition of done:

- Root `mvn test` runs every backend module.
- Cognitive app starts with a local profile.
- Agent-FTE WebSocket endpoint can accept a prompt and return a deterministic mock response.
- All three frontend builds either pass or the unused/duplicative frontend is formally removed.

### Phase 1: Align API contracts and frontend flows

Goal: docs, diagrams, backend routes, and frontend calls agree.

1. Create an API contract file for AISP, PISP, TPP onboarding, SDK download, MCP config, and WebSocket messages.
2. Implement missing controller endpoints or update diagrams/docs to reflect the current reduced scope.
3. Replace hardcoded frontend URLs with environment variables.
4. Remove or consolidate duplicate portal surfaces: choose Vite `frontend-x-bank-souq`, Next.js `developer-portal`, or a clear split where each has a distinct owner and route.
5. Fix HITL agent role mapping by adding an `ARCHITECTURE` role or removing the option.
6. Add controller tests that verify each documented route exists and returns the agreed response shape.

Definition of done:

- All documented routes have implementation or an explicit "future" marker.
- Developer portal TPP onboarding calls a real backend endpoint.
- HITL dashboard can select only valid `AgentFteRole` values.

### Phase 2: Replace security and identity mocks with ports

Goal: production controls are explicit ports with safe mock adapters.

1. Introduce a `GuardrailPort` and adapters for local mock guardrails, Kong/Kong plugin checks, or an external security model.
2. Consolidate `Agent3Scoper` and `AiDataSanitizer` into a real `DataSanitizer`/`PiiTokenizationService` port that hashes/tokenizes PII and stores a reconstruction map outside prompt context.
3. Add a `DpopValidator` and OAuth scope enforcement for Open Finance endpoints.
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
2. Implement a semantic-cache service around pgvector with embedding dimensions/config, trust scoring, and pre-write guardrails.
3. Implement payment command persistence and the transactional outbox in `mediator-layer`.
4. Add an outbox publisher or CDC integration and wire Kafka topics through config.
5. Implement ACL request/response models and a real SOAP/HTTP adapter boundary for Finacle/FinOne.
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

## Suggested First Sprint

1. Create root Maven parent and align Java/Spring versions.
2. Add local mock `LlmClient`, `AiModelClient`, and `WorkflowClient` configuration.
3. Fix `OpenFinanceController` Temporal usage and add Spring context tests.
4. Fix Vite TypeScript build errors.
5. Replace scaffold READMEs for the three frontend apps with actual run/build/API docs.
6. Add an `api-contract.md` that resolves endpoint naming conflicts before more code is written.

These six items would turn the repository from a strong architectural prototype into a runnable baseline. After that, the deeper security/data/infrastructure refactors can happen without everyone guessing which version of the platform is real.
