# High-Level Design (HLD)
**Project:** OPF-Agentive-Platform-V3

## 1. Executive Summary
The OPF-Agentive-Platform-V3 translates legacy core banking requests into unified Open Finance CBUAE standards.

## 2. Architecture Context
![System Context](diagrams/rendered/C4_Context_v3.svg)

## 4. Core Workflows (Agentive Flows)

Instead of hardcoded APIs, core flows are represented by dynamic **Agent Workflows**:
- **MCP Server Flow**: Autonomous LLMs interact with the platform natively through the MCP server, discovering tools (`nebras_initiate_consent`, `nebras_execute_salary_batch`) and executing banking intents via JSON-RPC.
- **TPP Admission**: Autonomous review of third-party onboarding evidence, with high-risk applications routed to a Human-in-the-Loop reviewer before `TppProvisioningService` issues IdP credentials through a local or Keycloak adapter.
- **Account Retrieval (`GET /open-banking/v3.1/aisp/accounts`)**: The cognitive layer enters through `OpenFinanceController`, delegates to `FetchAccountsUseCase`, and crosses the `OpenFinanceWorkflowPort` into a local or Temporal workflow adapter.
- **Payment Initiation (`POST /open-banking/v3.1/pisp/domestic-payments`)**: Target PISP flow. It remains a roadmap capability behind the mediator/outbox and ACL hardening backlog.
- **Consent Generation (SCA)**: `ConsentManagementService` owns consent creation, authorisation, expiry, revocation, re-authentication signalling, and requested-scope validation.
- **Regulated API Token Boundary**: `ApiSecurityConfig` protects internal, developer, and Open Finance API families with stateless OAuth2 resource-server rules. `JwtClaimAuthorizationManager` enforces configured issuer, audience, scope, identity type, token expiry, and client binding before controller/use-case execution.
- **Autonomous Event Ingestion**: `AgentIngestionKafkaListener` continuously polls OpenFinance webhooks and delegates them strictly to the `AUTONOMOUS_INGESTION` Agent-FTE role, completely bypassing synchronous REST flows.
- **Agent-FTE Architecture Factory**: `AgentFteCatalog` employs 10 roles. Agent6 creates OPF microservice HLD/LLD boilerplate using UAECB domain decomposition, DDD, hexagonal ports, ACL/mediator integration, silver-copy resilience, JVM guidance, and HITL estimates. Agents7-10 cover DevSecOps, data lifecycle, SRE sizing, and business architecture.

## 3. High-Level Components
- **Kong API Gateway (North-South):** Secures incoming REST TPP traffic and manages OAuth2/OIDC boundaries.
- **Kong AI Gateway:** DB-less sandbox gateway target for AI intent routing, prompt/tool policy checks, and rate limiting.
- **Cognitive Layer (Spring Boot + Temporal ports):** Orchestrates Open Finance account access and TPP admission workflow boundaries.
- **Identity Access Service:** Implements SCA consent lifecycle, TPP admission provisioning, and Spring Security JWT claim gates with hexagonal ports.
- **Agent-FTE Workforce:** Ten cataloged agents with seeded identities, memory sessions, token budgets, prompts, skill sources, and collaboration boundaries.
- **Mediator (CQRS/Saga):** Target boundary for distributed transaction state and outbox-backed command execution.
- **Legacy Systems:** Finacle & FinOne core integration via ACL.

## 4. Key Architectural Decisions
- Use of localized LLMs to maintain Data Sovereignty.
- Bounded context design avoiding "Big Bang" monolith refactoring.
