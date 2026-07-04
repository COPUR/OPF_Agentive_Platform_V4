# OPF-Agentive-Platform-V3 System Architecture

This document outlines the core architectural components of the Agentive-OpenFinance-BAAS platform. The goal is to convert legacy Banking as a Service (BaaS) interfaces into UAECB OpenFinance-compliant endpoints via an Agentive Interface.

## System Architecture Overview

![C4 Container Diagram](diagrams/rendered/C4_Container_v3.svg)

## Frontend & Presentation Layer
- **Developer Portal (React/Vite)**: `frontend-x-bank-souq` provides the current dashboard, API catalogue, and TPP onboarding surface.
- **Presentation Layer Apps (Next.js shells)**: `presentation-layer/developer-portal` and `presentation-layer/internal-hitl-dashboard` are separate portal/HITL shells that need route ownership hardening before production use.

## Security & Access Management
- **Kong API Gateway (North-South)**: Banks extensively use Kong to manage Open Banking compliance (PSD2, CDR), handling strict mTLS, OAuth2/OIDC, and Consent Orchestration when dealing with external Third-Party Providers.
- **Kong Mesh / Kuma (East-West)**: Used internally to enforce Zero-Trust architectures. By enforcing mTLS between every single microservice pod and applying centralized OPA (Open Policy Agent) rules, they prevent lateral movement during breaches.
- **Kong AI Gateway**: Early adopters are utilizing it for Autonomous Guardrails (Prompt Injection protection, PII scrubbing) and Intelligent Routing (dynamically switching between OpenAI, Anthropic, or internal Llama models to manage costs and data privacy). This stateless gateway is integrated directly into the Kong Mesh.
- **Identity Resource Server Gates**: The identity-access service now has a stateless OAuth2 resource-server filter chain. It enforces configured issuer, audience, scope, identity family, expiry, and client binding for internal consent, internal TPP provisioning, developer admission, and AISP account routes.
- **Agent Identity Management (IAM)**: A strict **Hexagonal Architecture** separates Agent credentials. `AgentIdentityProviderPort` resolves `AgentIdentityProfile` data through a local `MockCorporateIdpAdapter` today, with production vault/IdP integration kept as an explicit adapter boundary.
- **AI Security (Context Protection)**: Incoming payloads are scanned by a brand-agnostic, pluggable **AI Guardrail** layer (adaptable to internal Security LLMs, Nvidia NeMo, or Lakera) to prevent **Context Poisoning** and prompt injection. This ensures malicious RAG payloads cannot manipulate Agent intents.

## AI & Cognitive Agent-FTE Layer
![AI Cognitive Architecture](diagrams/rendered/AI_Cognitive_Architecture_v3.svg)

- **Agent-FTE Models**: `AgentFteCatalog` now defines 10 employed Agent-FTE roles, from `AUTONOMOUS_INGESTION` through `BUSINESS_ARCHITECT`. Agents 6-10 add OPF microservice architecture, brand-agnostic DevSecOps, regulated data architecture, Open Finance SRE architecture, and business architecture. See [Agent-FTE Workforce](agent_fte_workforce_v3.md).
- **Scrum Ceremonies Automation**: Governed by Temporal workflows (`ScrumCeremoniesActivitiesImpl`), these agents execute daily standups, review PRDs, and update agile boards.
- **Skill Evolution**: The `SkillEvolutionWorkflow` tracks Agent task completions, automatically boosting their capability scores recursively (+86% TDD enforcement).
- **Agent Economics**: An `FteCostOptimizer` evaluates token costs and orchestrates real-time AI usage budgets to prevent runaway cloud expenses.

## Orchestration & Event-Driven Event Ingestion Layers
- **Autonomous Kafka Ingestion**: OpenFinance webhooks pushed to the `cbuae.openfinance.events` topic are automatically trapped by `AgentIngestionKafkaListener` and dispatched directly to the `AUTONOMOUS_INGESTION` Agent without human oversight.

![Event Ingestion Flow](diagrams/rendered/Event_Ingestion_Sequence_v3.svg)

- **Mediator Layer (CQRS/Event Sourcing)**: Owns the target outbox/event flow for payment commands. The current module is a scaffold and remains part of the P1 resilience backlog.
- **Storage Strategy**: Golden CDC source replicated to a Silver Copy to support CQRS for Read Services.

## Integration & Legacy Layers
- **Anti-Corruption Layer (ACL)**: Spring Boot + MuleSoft wrapping legacy endpoints.
- **BackEnd Systems**: 
  - FinOne (Customer API)
  - Finacle (Core Banking API - Legacy)
