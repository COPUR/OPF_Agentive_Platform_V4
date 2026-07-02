# API Definitions & AI Anatomy
**Project:** OPF-Agentive-Platform-V3

This document outlines the API specifications required for UAECB OpenFinance compliance, alongside the detailed Tripartite AI Anatomy powering the Agentive workflows.

---

## Part 1: Open Finance API Endpoints

The versioned API contract is maintained in [`docs/api/opf-agentive-platform-v3-api-contract-v0.1.0-openapi-3.1.yaml`](api/opf-agentive-platform-v3-api-contract-v0.1.0-openapi-3.1.yaml). The identity-access service now enforces stateless Spring Security resource-server gates for issuer, audience, scope, identity type, expiry, and client binding. DPoP proof validation, Kong policy rollout, and mesh mTLS enforcement remain P0/P1 hardening items tracked in the backlog.

### 1.0 Implemented Token Gates
| API family | Audience | Required scope | Allowed identity type |
| :--- | :--- | :--- | :--- |
| Developer portal TPP admission | `opf-developer-api` | `portal:tpp.apply` | `TPP` |
| Internal SCA consent | `opf-internal-api` | `internal:consent.manage` | `INTERNAL_OPERATOR`, `LFI`, `AGENT_FTE` |
| Internal TPP provisioning | `opf-internal-api` | `internal:tpp.provision` | `INTERNAL_OPERATOR`, `LFI`, `AGENT_FTE` |
| Open Finance AISP accounts | `opf-open-finance-api` | `openfinance:accounts.read` | `TPP` |

All protected families require an unexpired token from the configured issuer and client binding through `client_id`/`azp` plus `cnf` confirmation or an explicit `opf_client_binding` claim. Runtime JWT signature verification is fail-closed unless `spring.security.oauth2.resourceserver.jwt.jwk-set-uri` or `spring.security.oauth2.resourceserver.jwt.issuer-uri` is configured. This is bearer-token claim enforcement; DPoP HTTP proof verification remains a separate backlog item.

### 1.1 Account Information Service Provider (AISP)
| Method | Endpoint | Description | Requires Consent |
| :--- | :--- | :--- | :--- |
| `GET` | `/open-banking/v3.1/aisp/accounts` | Retrieves a list of authorized accounts for the given user token. | Yes (AccountAccessConsent) |
| `GET` | `/open-banking/v3.1/aisp/accounts/{AccountId}/balances` | Target endpoint for real-time balances. | Yes (ReadBalances) |
| `GET` | `/open-banking/v3.1/aisp/accounts/{AccountId}/transactions` | Target endpoint for account transactions. | Yes (ReadTransactions) |

### 1.2 Payment Initiation Service Provider (PISP)
| Method | Endpoint | Description | Requires Consent |
| :--- | :--- | :--- | :--- |
| `POST` | `/open-banking/v3.1/pisp/domestic-payment-consents` | Target endpoint for payment consent creation. | Yes |
| `POST` | `/open-banking/v3.1/pisp/domestic-payments` | Target endpoint for payment execution after SCA. | Yes |

---

## Part 2: Kafka Autonomous Event Ingestion

To prevent aggressive polling from third-party applications, the CBUAE ecosystem emits asynchronous OpenFinance events via Apache Kafka.

The Agentive platform traps these using the `AgentIngestionKafkaListener` mapped to the `cbuae.openfinance.events` topic.

| Topic / Payload Trigger | Description | Autonomous Handling |
| :--- | :--- | :--- |
| `ConsentRevokedEvent` | Fired when a user revokes their SCA Consent. | Pushed to `AUTONOMOUS_INGESTION` Agent to dynamically scrub DBs. |
| `PaymentSettledEvent` | Fired by the Saga Orchestrator post Finacle clear. | Pushed to Agent to asynchronously notify Jira/GitHub WebClients. |

---

## Part 3: Tripartite AI Anatomy (The Sandwich Pattern)

The Agentive platform is built on a "Sandwich" architecture, separating deterministic code execution from non-deterministic language generation.

### 3.1 The Model Layer (The "Meat")
- **Foundation:** Self-hosted Llama-3 endpoints configured via vLLM inference servers. This ensures absolute Data Sovereignty (no PII leaves the VPC).
- **Semantic Cache:** Queries are intercepted by `pgvector`. If an identical conceptual query was recently processed (e.g., "What is the status of payment X?"), the vectorized DB returns the cached answer in <20ms, bypassing inference CapEx entirely.

### 3.2 The Cognitive Layer (The "Brain")
- **Agentive Orchestration**: Powered by the **Temporal SDK** utilizing Multi-Agent Workflows rather than static Sagas.
- **Workflow Steps**:
  1. **Intent Extraction**: Model Cascade directs the query to either an SLM or massive LLM based on decision complexity.
  2. **Circuit Breaking (Graceful Degradation)**: If the foundational LLMs fail or hallucinate non-existent API parameters, the system gracefully falls back to deterministic rule-based algorithms rather than throwing fatal API errors.

### PII Scrubbing
If the LLM generates a response or requests a tool execution, it must be scrubbed before passing backward down the sandwich layer. The current code uses `AiDataSanitizer` and `Agent3Scoper` for first-pass redaction; structured field classification and token reconstruction remain backlog items.

## Model Context Protocol (MCP) Integration
The highest-level interface to our API Anatomy is the **MCP Server**. By wrapping our Open Finance tools (`nebras_initiate_consent`, `nebras_execute_salary_batch`) within the Model Context Protocol, we allow external LLM Agents (e.g., Claude) to interface directly with our Cognitive Layer without requiring manual API integration by third-party developers.

### 3.3 The Harness Layer & AI Gateway (The "Guardrails")
- **Kong AI Gateway Target**: Operating as the primary ingress point for AI workloads, this gateway performs prompt/tool policy checks, token/rate controls, and consent-bound routing before traffic reaches the Temporal or Agent-FTE orchestration layers.
- **AI Security (Pluggable Guardrails)**: Before ANY user payload enters the foundational models, a brand-agnostic Guardrail Interceptor inspects the vectors and chat history to block Prompt Injections and **Context Poisoning**. This architecture allows for swapping between internal Security SLMs, Nvidia NeMo Guardrails, or Lakera without code rewrites.
- **Data Obfuscator (Agent 3 Scoper)**: A strict Java interface that parses all outgoing prompts to the Model Layer and hashes PII (Account Numbers, EIDs) using SHA-256 before inference.
- **Productivity Telemetry**: Runs asynchronously to log anonymized DORA metrics from agent execution, ensuring psychological safety while providing deep flow insights.
