# Technology Architecture
**Project:** OPF-Agentive-Platform-V3
**Version:** v3

This document outlines the concrete technology stack powering the Agentive Open Finance Platform, designed for extreme scalability, data sovereignty, and zero-trust security.

## 1. Deployment Platform & Infrastructure (ROSA IaC)
- **Orchestration**: Red Hat OpenShift on AWS (ROSA). We use explicit Terraform (`main.tf`) Node Pools:
  - **Core Microservices**: `m6g.xlarge` instances dedicated solely to the synchronous, Hexagonal transactional APIs.
  - **Agentive Spot Pool**: `r6g.2xlarge` Spot Instances to optimize heavy memory workloads (embedding generation, cognitive processing) without starving the core transactional APIs.
- **Service Mesh**: Istio. All pods are injected with Envoy proxy sidecars for mTLS.
- **Strict Sandboxing**: Autonomous agents executing code are isolated in strict sandboxed environments (**WASM** or **gVisor**) to mitigate cyber risks.

## 2. Application Layer (Frontend & Backend)
- **Frontend surfaces**: `frontend-x-bank-souq` is the current React/Vite portal. `presentation-layer/developer-portal` and `presentation-layer/internal-hitl-dashboard` are Next.js shells tracked separately from the implemented Vite portal.
- **Gateway & WebSockets**: Kong API/AI Gateway is the target ingress pattern. `AgentFteWebSocketHandler` exists in `ai-patterns`; production route ownership and gateway policies remain backlog items.
- **Microservices Core**: Java 17, Spring Boot 3.x, and Temporal SDK are the current Maven baseline.
- **Identity Provider (IAM)**: Strict **Hexagonal Architecture** manages Agent identities via `AgentIdentityProviderPort` and local `MockCorporateIdpAdapter`, manages TPP IdP clients via `IdpClientProvisioningPort` with local and Keycloak adapters, and enforces Spring Security OAuth2 resource-server claim gates in `identity-access/party-data-service`.

## 3. Cognitive Agent-FTE Workflow Engine
- **Framework**: Model Context Protocol (MCP) SDK, LangChain4j, Temporal SDK.
- **Agent Workforce Catalog**: `AgentFteCatalog` defines the governed 10-role workforce used by onboarding, harness routing, seeded identity profiles, and prompt configuration. Agents 6-10 extend the original delivery line into OPF microservice HLD/LLD architecture, brand-agnostic DevSecOps, regulated data lifecycle design, SRE sizing, and business architecture.
- **Agent Workflows**: Built on Temporal to handle durable execution. `SkillEvolutionWorkflow` orchestrates continuous learning loops, boosting agent mastery dynamically, while `ScrumCeremoniesActivitiesImpl` automates agile routines.
- **WebSocket Streaming**: Streaming responses push directly from Temporal workers through Virtual Threads to the frontend without blocking the HTTP thread pool.

## 4. 12-Factor API Integrations & Economics
- **12-Factor WebClient Adapters**: Outbound connections (like `WebClientGithubAdapter` and `WebClientJiraAdapter`) strictly adhere to the 12-Factor Config principle. Configurations and API endpoints are dynamically loaded via `@Value` annotations from environment properties.
- **Agent Economics**: Token costs are managed by `FteCostOptimizer`. When an AI task is dispatched, the system proactively authorizes and consumes tokens. If an `InsufficientFteBudgetException` occurs, it is trapped and routed back to the HITL dashboard to prevent unhandled API explosions.
- **Operational Excellence Routing**: The OPF microservices line routes Agent6 architecture work through ACL, mediator, silver-copy, resilience, JVM tuning, and Center of Excellence guidance. Agent7 and Agent9 provide deployment, DORA/SLO, and release-readiness controls; Agent8 contributes service-level data requirements and retention models for regulated LFI operation.

## 5. Mediator & Async Streaming
- **Event Broker**: Confluent Kafka. Serves as the central nervous system for OpenFinance webhooks. The `AgentIngestionKafkaListener` subscribes to the `cbuae.openfinance.events` topic and directly triggers the autonomous Agent-FTEs.

## 6. Security Architecture
![Agent Identity Sequence Diagram](diagrams/rendered/Agent_Identity_Sequence_v3.svg)
- **Identity Decoupling**: Each Agent FTE operates with a distinct `AgentIdentityProfile`. The local adapter keeps demo identity deterministic; production vault and secrets integration are explicit future adapters, not implicit runtime behavior.
- **API Claim Enforcement**: `ApiSecurityConfig` maps `/internal/sca/**` to `internal:consent.manage`, `/internal/keycloak/provision` to `internal:tpp.provision`, `/souq/tpps/**` to `portal:tpp.apply`, and `/open-banking/v3.1/aisp/accounts` to `openfinance:accounts.read`. `JwtClaimAuthorizationManager` also checks issuer, audience, expiry, identity family, and client binding.
- **JWT Decoder Configuration**: identity-access fails closed unless a deployment configures `spring.security.oauth2.resourceserver.jwt.jwk-set-uri` or `spring.security.oauth2.resourceserver.jwt.issuer-uri`. This keeps local scaffolding from becoming an implicit demo-token bypass.
