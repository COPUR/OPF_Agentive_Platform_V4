# Low-Level Design (LLD)
**Project:** OPF-Agentive-Platform-V3

## 1. Component Interactions
![Component Diagram](diagrams/rendered/C4_Component_v3.svg)

> **Deep Dive:** For an exhaustive breakdown of the specific Open Finance API Endpoints, Webhook configurations, and the Tripartite AI Architecture (Harness + Cognitive + Model) powering these interactions, please refer to the [API Definitions & AI Anatomy](api_and_ai_anatomy_v3.md) documentation.

## 2. Low-Level Agentive Flow (Harness & Economics)
The following describes the exact routing paths for the AI components:
- **`AgentFteCatalog`**: Defines the 10 employed Agent-FTEs, including role number, display name, default skill, system prompt, seeded identity, RBAC roles, skill-source links, responsibilities, and collaborators.
- **`FteHarnessCoordinator`**: Acts as the central traffic controller. Receives prompts via `AgentFteWebSocketHandler` or `AgentIngestionKafkaListener`.
- **`FteCostOptimizer`**: Before execution, the Coordinator delegates to the Optimizer to assert budget constraints using `AgentFteData`.
- **`ModelAgnosticHarness`**: The Temporal workflow executing the prompt. It retrieves the conversation context from `SessionMemory` inside MongoDB.
- **`12-Factor WebClient Ports`**: The Harness translates intent into programmatic actions via strictly decoupled Hexagonal outbound ports (`WebClientGithubAdapter`, `WebClientJiraAdapter`), loaded via Spring `@Value` configs.

Agents 6-10 extend the workflow beyond Scrum/telemetry into OPF delivery automation: Agent6 generates OPF microservice HLD/LLD, Agent7 derives DevSecOps controls, Agent8 owns data lifecycle requirements, Agent9 performs SRE sizing and reliability review, and Agent10 maps business capabilities to executable epics.

![Sequence Diagram](diagrams/rendered/Sequence_Diagram_v3.svg)

## 3. State Management
The current executable state model covers SCA consent and TPP admission. Payment saga/outbox states remain part of the mediator hardening backlog.
![Consent and TPP State Machines](diagrams/rendered/State_Machine_v3.svg)

## 4. Identity-Access Security Components
- `ApiSecurityConfig`: stateless Spring Security filter chain for `/internal/sca/**`, `/internal/keycloak/provision`, `/souq/tpps/**`, and `/open-banking/v3.1/aisp/accounts`.
- `OpenFinanceJwtAuthenticationConverter`: maps OAuth scopes, roles, and `opf_identity_type`/`identity_type`/`client_type` claims into authorities.
- `JwtClaimAuthorizationManager`: denies requests unless issuer, audience, required scope, allowed identity type, expiry, and client binding are all present and valid.
- `JwtDecoder`: uses the configured Spring `jwk-set-uri` or `issuer-uri`; without either setting the decoder fails closed instead of accepting unsigned/local tokens.

## 5. Database Schema (Silver Copy)
- `party_data`: Target MongoDB document store for party profiles, consent records, TPP applications, and memory-bank records. Current consent and TPP repositories have in-memory adapters behind ports, with Mongo persistence tracked in the backlog.
- `transaction_outbox`: Planned mediator persistence for unsynced events before Kafka publishing.
