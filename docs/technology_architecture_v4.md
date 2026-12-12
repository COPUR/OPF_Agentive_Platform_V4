# Technology Architecture
**Project:** OPF_Agentive_Platform_V4
**Version:** v4

This document outlines the concrete technology stack powering the Agentive Open Finance Platform, designed for extreme scalability, data sovereignty, and zero-trust security.

## 1. Deployment Platform & Infrastructure (Amazon EKS IaC & KRaft Kafka)
- **Orchestration**: Amazon EKS (`aws_eks_cluster.eks_cluster` / `opf-eks-cluster` in `infrastructure/terraform/main.tf`). We use explicit Terraform Node Pools:
  - **Core Microservices**: `m6g.xlarge` instances dedicated solely to the synchronous, Hexagonal transactional APIs.
  - **Agentive Spot Pool**: `r6g.2xlarge` Spot Instances to optimize heavy memory workloads (embedding generation, cognitive processing) without starving the core transactional APIs.
- **Messaging (Zookeeper-less KRaft)**: Both local compose (`infrastructure/sandbox/docker-compose.yml`) and Kubernetes manifests (`infrastructure/openshift/03-temporal-kafka.yaml`) run Apache Kafka in native KRaft mode (`broker,controller`, `KAFKA_NODE_ID=1`, `KAFKA_CONTROLLER_QUORUM_VOTERS`), removing the legacy Zookeeper dependency.
- **Service Mesh**: Istio. All pods are injected with Envoy proxy sidecars for mTLS.
- **Strict Sandboxing**: Autonomous agents executing code are isolated in strict sandboxed environments (**WASM** or **gVisor**) to mitigate cyber risks.

## 2. Application Layer (Frontend & Backend)
- **Frontend surfaces**: `frontend-x-bank-souq` is the current React/Vite portal. `presentation-layer/developer-portal` and `presentation-layer/internal-hitl-dashboard` are Next.js shells tracked separately from the implemented Vite portal.
- **Gateway & WebSockets**: Kong API/AI Gateway is the target ingress pattern. `AgentFteWebSocketHandler` exists in `ai-patterns`; production route ownership and gateway policies remain backlog items.
- **Microservices Core**: Root Maven aggregator [`pom.xml`](../pom.xml) runs all 6 modules on the **latest Java LTS runtime (`Java 25`)** emitting **native `--release 25` classfiles** (major version `69`) under **Spring Boot `4.1.2`** modular starters (`spring-boot-starter-webmvc`, `spring-boot-starter-security-oauth2-resource-server`, `spring-boot-starter-webmvc-test`, enforced via `FORBIDDEN_CLASSIC_STARTERS`; Spring Framework `7.0.10`, Spring Kafka `4.1.2` / Kafka `4.2.2` `@RetryableTopic` + `@BackOff` + `.dlt` verified end-to-end against `@EmbeddedKafka`, Hibernate `7` JPA adapters in `mediator-layer` validated against PostgreSQL `17.11-alpine` Testcontainers via `V1__mediator_payment_outbox.sql` with zero domain JPA leakage, unified Jackson `3.1.7` / `tools.jackson.databind` with zero `com.fasterxml.jackson.databind`, plus zero legacy `org.springframework.retry`, `javax.*`, `@MockBean`/`@SpyBean`, or `WebSecurityConfigurerAdapter` enforced via `FORBIDDEN_SOURCE_IDIOMS` in [`validate_java_lts_boot4.py`](../scripts/validate_java_lts_boot4.py),   and `McpToolExecutionAdmissionGate` catching `tools.jackson.core.JacksonException`), validated per module behind a single `@Validated @ConfigurationProperties` loader (`AiPatternsModuleProperties`, `CognitiveModuleProperties`, `MediatorModuleProperties`, `AclModuleProperties`, `PartyModuleProperties`) with zero scattered `@Value` and zero deprecated Boot 4 property keys under `spring-boot-properties-migrator` (`spring.mongodb.uri`), audited against the [OpenRewrite Boot 4 Dry-Run Report](ci/openrewrite-boot4-dryrun-report-v4.md), with ByteBuddy `1.18.15`, Mockito `5.23.0`, JaCoCo `0.8.15` (86% gate on coverage-gated slices; 90% security package gate), and Temporal SDK `1.22.3` (`OPF4-US-014` / `OPF-18` / `OPF-18.2`..`OPF-18.9`).
- **Identity Provider (IAM) & FAPI 2.0 Sandbox**: Strict **Hexagonal Architecture** manages Agent identities via `AgentIdentityProviderPort` and local `MockCorporateIdpAdapter`, manages TPP IdP clients via `IdpClientProvisioningPort` with local and Keycloak adapters, and enforces Spring Security OAuth2 resource-server claim gates, `DpopProofValidator` (RFC 9449), `Fapi2JarmAndJweService` (PKCE S256, JARM RS256, AES-256-GCM JWE), `ApiSunsetAndDeprecationFilter` (RFC 8594 `/v1/` `Deprecation`/`Sunset`/`Link` headers + `X-Request-ID`/`traceparent`), and `DeveloperPortalSandboxController` (`/portal/sandbox/*` with RFC 9457 `ProblemDetail`) in `identity-access/party-data-service`.
- **Observability & Telemetry Stack**: [`observability/otel-collector-config.yaml`](../observability/otel-collector-config.yaml) configures OTLP gRPC (`4317`) and HTTP (`4318`) pipelines with `attributes/pii_redact` (removing `authorization` and `dpop`) to Tempo, Loki, and Prometheus (`:8889`), paired with [`observability/grafana-api-gateway-dashboard.json`](../observability/grafana-api-gateway-dashboard.json) (`opf-v4-gateway-slo`) for p95 latency, RFC 9457 error rates, and Kafka outbox lag.

## 3. Cognitive Agent-FTE Workflow Engine
- **Framework**: Model Context Protocol (MCP) SDK, LangChain4j, Temporal SDK.
- **Canonical AI-Native Bibles**: [AI-Native Architecture Pillars Bible](ai-native-pillars.md) governs strategic AI workload constraints, while [AI-Native MCP Agent Communication Bible](ai-native.md) governs runtime MCP, harness, memory, HITL, traceability, and kill-switch controls.
- **Model-Agnostic Communication Contract**: MCP tools are exposed through stable schemas while the harness owns identity, scope, budget, model-route selection, memory boundaries, HITL escalation, trace context, and evidence. See [AI-Native MCP Agent Communication](ai-native.md).
- **Deterministic Reuse / Semantic Cache Runtime**: `SemanticCacheGate` is the implemented first-class path between AI Security screening and model routing. It uses `SemanticCachePolicy`, `DeterministicEmbeddingGenerator`, `SemanticCacheStorePort`, and `SemanticCacheTelemetryPort` for key policy, privacy scoping, freshness checks, hit/miss telemetry, and deterministic reuse. `InMemorySemanticCacheStore` is the local adapter; `pgvector` remains the production adapter target.
- **Probabilistic-to-Deterministic Sandwich Runtime**: `ModelAgnosticHarness` invokes `ProbabilisticToDeterministicSandwich` after model inference and sanitization so accepted outputs, deterministic fallbacks, and HITL-required blocks are decided before memory writes or side effects.
- **Agent Workforce Catalog**: `AgentFteCatalog` defines the governed 10-role workforce used by onboarding, harness routing, seeded identity profiles, and prompt configuration. Agents 6-10 extend the original delivery line into OPF microservice HLD/LLD architecture, brand-agnostic DevSecOps, regulated data lifecycle design, SRE sizing, and business architecture.
- **Agent Workflows**: Built on Temporal to handle durable execution. `SkillEvolutionWorkflow` orchestrates continuous learning loops, boosting agent mastery dynamically, while `ScrumCeremoniesActivitiesImpl` automates agile routines.
- **Agentive SDLC Workflow**: `SdlcArchitectureWorkflow` handles Jira PRD/BRD intake through architecture, TDD, DevSecOps, Slack/Jira/Confluence coordination, W3C traceability, and deployment memory updates. The matching CI/CD control line is `.github/workflows/opf-devsecops-v4.yml`.
- **WebSocket Streaming**: Streaming responses push directly from Temporal workers through Virtual Threads to the frontend without blocking the HTTP thread pool.

## 4. 12-Factor API Integrations & Economics
- **12-Factor WebClient Adapters**: Outbound connections (like `WebClientGithubAdapter` and `WebClientJiraAdapter`) strictly adhere to the 12-Factor Config principle. Configurations and API endpoints are bound via the module's single `@Validated @ConfigurationProperties` loader (`AiPatternsModuleProperties`) from environment properties.
- **Agent Economics**: Token costs are managed by `FteCostOptimizer`. When an AI task is dispatched, the system proactively authorizes and consumes tokens. If an `InsufficientFteBudgetException` occurs, it is trapped and routed back to the HITL dashboard to prevent unhandled API explosions.
- **Prompt Optimization Without SPOF**: Prompt compression, context ranking, and model routing are target harness policies. They must be stateless, replicated, and backed by deterministic fallback templates so the platform does not depend on one prompt optimizer LLM provider.
- **AI Cost Telemetry**: `AiEconomicsCalculator` provides the monetary formula baseline. Production telemetry must capture actual input/output tokens, guardrail tokens, retrieval cost, model route, W3C trace context, epoch fields, Jira epic, and Agent-FTE role.
- **Operational Excellence Routing**: The OPF microservices line routes Agent6 architecture work through ACL, mediator, silver-copy, resilience, JVM tuning, and Center of Excellence guidance. Agent7 and Agent9 provide deployment, DORA/SLO, and release-readiness controls; Agent8 contributes service-level data requirements and retention models for regulated LFI operation.
- **JVM High-Load Baseline**: Core transactional services must be isolated from agent/AI memory workloads, with explicit heap policy, GC policy, queue bounds, Temporal worker sizing, Kafka consumer limits, backpressure, graceful shutdown, and OpenTelemetry metrics.

![AI-Native Bible Governance](diagrams/rendered/AI_Native_Bible_Governance_v4.svg)

![Probabilistic to Deterministic Sandwich Model](diagrams/rendered/Probabilistic_Deterministic_Sandwich_Model_v4.svg)

![Semantic Cache Gate Component](diagrams/rendered/Semantic_Cache_Gate_Component_v4.svg)

## 5. Mediator & Async Streaming
- **Event Broker**: Confluent Kafka. Serves as the central nervous system for OpenFinance webhooks. The `AgentIngestionKafkaListener` subscribes to the `cbuae.openfinance.events` topic and directly triggers the autonomous Agent-FTEs.

## 6. Security Architecture
![Agent Identity Sequence Diagram](diagrams/rendered/Agent_Identity_Sequence_v4.svg)
- **Identity Decoupling**: Each Agent FTE operates with a distinct `AgentIdentityProfile`. The local adapter keeps demo identity deterministic; production vault and secrets integration are explicit future adapters, not implicit runtime behavior.
- **API Claim Enforcement**: `ApiSecurityConfig` maps `/internal/sca/**` to `internal:consent.manage`, `/internal/keycloak/provision` to `internal:tpp.provision`, `/souq/tpps/**` to `portal:tpp.apply`, and `/open-banking/v3.1/aisp/accounts` to `openfinance:accounts.read`. `JwtClaimAuthorizationManager` also checks issuer, audience, expiry, identity family, and client binding.
- **JWT Decoder Configuration**: identity-access fails closed unless a deployment configures `spring.security.oauth2.resourceserver.jwt.jwk-set-uri` or `spring.security.oauth2.resourceserver.jwt.issuer-uri`. This keeps local scaffolding from becoming an implicit demo-token bypass.
