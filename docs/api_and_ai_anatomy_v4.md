# API Definitions & AI Anatomy
**Project:** OPF_Agentive_Platform_V4

This document outlines the API specifications required for CBUAE Open Finance compliance, alongside the detailed Tripartite AI Anatomy powering the Agentive workflows.

---

## Part 1: Open Finance API Endpoints

The versioned API contract is maintained in [`docs/api/opf-agentive-platform-v4-api-contract-v0.1.0-openapi-3.1.yaml`](api/opf-agentive-platform-v4-api-contract-v0.1.0-openapi-3.1.yaml). The `identity-access/party-data-service` module enforces stateless Spring Security resource-server gates (issuer, audience, scope, identity type, expiry, client binding), RFC 8705 `MtlsCertificateBindingValidator` (`cnf.x5t#S256` + Istio XFCC SPIFFE verification), RFC 9449 `DpopProofValidator`, `Fapi2JarmAndJweService` (PKCE S256, JARM RS256, AES-256-GCM JWE), RFC 8594 `/v1/` `Deprecation`/`Sunset`/`Link` and W3C `traceparent` headers via `ApiSunsetAndDeprecationFilter`, and self-service FAPI 2.0 sandbox endpoints via `DeveloperPortalSandboxController` (`/portal/sandbox/*` with RFC 9457 `ProblemDetail`). Kong `mtls-auth`, Istio `PeerAuthentication: STRICT` / `AuthorizationPolicy`, and executable CAAP/FAPI 2.0 CI compliance tests (`CaapFapi2ExecutableComplianceCiTest`) are documented in [mTLS Enforcement & CAAP / FAPI 2.0 Executable CI Controls](mtls_caap_fapi2_controls_v4.md), and five-family (`TPP`, `LFI`, `CUSTOMER`, `INTERNAL_OPERATOR`, `AGENT_FTE`) identity separation across all gateways and microservices is documented in [Cross-Gateway & Microservice Identity Separation Controls](identity_separation_controls_v4.md).

### 1.0 Implemented Token Gates
| API family | Audience | Required scope | Allowed identity type |
| :--- | :--- | :--- | :--- |
| Developer portal TPP admission | `opf-developer-api` | `portal:tpp.apply` | `TPP` |
| Internal SCA consent | `opf-internal-api` | `internal:consent.manage` | `INTERNAL_OPERATOR`, `LFI`, `AGENT_FTE` |
| Internal TPP provisioning | `opf-internal-api` | `internal:tpp.provision` | `INTERNAL_OPERATOR`, `LFI`, `AGENT_FTE` |
| Open Finance AISP accounts | `opf-open-finance-api` | `openfinance:accounts.read` | `TPP` |

All protected families require an unexpired token from the configured issuer and client binding through `client_id`/`azp` plus `cnf` confirmation or an explicit `opf_client_binding` claim. Runtime JWT signature verification is fail-closed unless `spring.security.oauth2.resourceserver.jwt.jwk-set-uri` or `spring.security.oauth2.resourceserver.jwt.issuer-uri` is configured. Server-side RFC 8705 mTLS certificate-bound token verification (`MtlsCertificateBindingValidator`), RFC 9449 DPoP proof validation (`DpopProofValidator`), FAPI 2.0 PKCE/JARM/JWE cryptographic helpers (`Fapi2JarmAndJweService`), Kong/Istio declarative mTLS manifests, and executable CAAP/FAPI 2.0 CI tests (`CaapFapi2ExecutableComplianceCiTest`) are implemented in `identity-access/party-data-service` and `infrastructure/`; see [mTLS & CAAP/FAPI 2.0 Controls](mtls_caap_fapi2_controls_v4.md).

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

To prevent aggressive polling from third-party applications, the CBUAE ecosystem emits asynchronous Open Finance events via Apache Kafka.

The Agentive platform traps these using the `AgentIngestionKafkaListener` mapped to the `cbuae.openfinance.events` topic.

| Topic / Payload Trigger | Description | Autonomous Handling |
| :--- | :--- | :--- |
| `ConsentRevokedEvent` | Fired when a user revokes their SCA Consent. | Pushed to `AUTONOMOUS_INGESTION` Agent to dynamically scrub DBs. |
| `PaymentSettledEvent` | Fired by the Saga Orchestrator after BaaS provider payment status clears. | Pushed to Agent to asynchronously notify Jira/GitHub WebClients. |

---

## Part 3: Tripartite AI Anatomy (The Sandwich Pattern)

The Agentive platform is built on a **Probabilistic-to-Deterministic Sandwich** architecture. It separates deterministic admission, non-deterministic language reasoning, and deterministic exit validation so model output cannot directly execute regulated side effects.

![Probabilistic to Deterministic Sandwich Model](diagrams/rendered/Probabilistic_Deterministic_Sandwich_Model_v4.svg)

![Probabilistic to Deterministic Sandwich Sequence](diagrams/rendered/Probabilistic_Deterministic_Sandwich_Sequence_v4.svg)

### 3.1 The Model Layer (The "Meat")
- **Foundation:** Self-hosted Llama-3 endpoints configured via vLLM inference servers. This ensures absolute Data Sovereignty (no PII leaves the VPC).
- **Deterministic Reuse / Semantic Cache Gate:** Queries are intercepted by `SemanticCacheGate` before model routing. The implemented baseline applies cache-key policy, deterministic embedding generation, privacy scoping, freshness checks, and hit/miss/stale/write telemetry. The local adapter is in-memory; `pgvector` remains the production adapter target.

### 3.2 The Cognitive Layer (The "Brain")
- **Agentive Orchestration**: Powered by the **Temporal SDK** utilizing Multi-Agent Workflows rather than static Sagas.
- **Workflow Steps**:
  1. **Intent Extraction**: Model Cascade directs the query to either an SLM or massive LLM based on decision complexity.
  2. **Circuit Breaking (Graceful Degradation)**: If the foundational LLMs fail or hallucinate non-existent API parameters, the system gracefully falls back to deterministic rule-based algorithms rather than throwing fatal API errors.
  3. **Deterministic Reuse**: `SemanticCacheGate` returns approved cached responses on fresh high-similarity hits and routes misses, stale entries, side-effect intents, and privacy blocks toward model or HITL handling.
  4. **Sandwich Determinism**: The baseline `ProbabilisticToDeterministicSandwich` converts model confidence, schema validity, policy safety, PII safety, memory trust, and side-effect intent into `ACCEPTED`, `DEGRADED_TO_DETERMINISTIC_RULE`, or `HITL_REQUIRED`.
  5. **Harness Enforcement**: `ModelAgnosticHarness` applies semantic-cache lookup before inference and applies the sandwich decision after inference and sanitization so uncertain output degrades to deterministic fallback and invalid output returns a HITL-required system alert before persistence.

### PII Scrubbing
If the LLM generates a response or requests a tool execution, it must be scrubbed before passing backward down the sandwich layer. The current code uses `AiDataSanitizer` and `Agent3Scoper` for first-pass redaction; structured field classification and token reconstruction remain backlog items.

## Model Context Protocol (MCP) Integration
The highest-level interface to our API Anatomy is the **MCP Server**. By wrapping Open Finance tools (`nebras_initiate_consent`, `nebras_execute_salary_batch`) within the Model Context Protocol, MCP-compliant agents can request governed OPF capabilities without bespoke API integration. MCP remains the tool contract; the model-agnostic harness owns identity, budget, DLP, consent, schema validation, memory boundaries, HITL gates, W3C trace context, and evidence capture. See [AI-Native MCP Agent Communication](ai-native.md).

### 3.3 The Harness Layer & AI Gateway (The "Guardrails")
![AI Security Control Plane](diagrams/rendered/AI_Security_Control_Plane_v4.svg)

- **Kong AI Gateway Target**: Operating as the primary ingress point for AI workloads, this gateway performs prompt/tool policy checks, token/rate controls, and consent-bound routing before traffic reaches the Temporal or Agent-FTE orchestration layers.
- **AI Security (Pluggable Guardrails)**: Before ANY user payload enters the foundational models, a brand-agnostic Guardrail Interceptor inspects the vectors and chat history to block Prompt Injections and **Context Poisoning**. This architecture allows for swapping between internal Security SLMs, Nvidia NeMo Guardrails, or Lakera without code rewrites.
- **Data Obfuscator (Agent 3 Scoper)**: A strict Java interface that parses all outgoing prompts to the Model Layer and hashes PII (Account Numbers, EIDs) using SHA-256 before inference.
- **Productivity Telemetry**: Runs asynchronously to log anonymized DORA metrics from agent execution, ensuring psychological safety while providing deep flow insights.
