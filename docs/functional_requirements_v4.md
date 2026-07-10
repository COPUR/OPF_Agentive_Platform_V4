# Functional Requirements V4

This document defines the functional requirement baseline for OPF_Agentive_Platform_V4. It separates implemented capability, target architecture, and backlog so HLD, LLD, CAB, ARB, delivery, and presentation materials use the same scope language.

## FR-1 TPP Admission And Developer Portal

| Requirement | Status | Evidence |
|---|---|---|
| Submit TPP application from developer portal API. | Implemented baseline | Versioned OpenAPI `/souq/tpps/apply`; identity-access TPP admission model and tests. |
| Capture requested scopes, reviewer decisions, risk status, evidence, and audit trail. | Implemented baseline | `identity-access/party-data-service` domain and application tests. |
| Provision IdP client credentials for approved TPPs through an adapter boundary. | Implemented baseline with local/Keycloak adapter target | `IdpClientProvisioningPort`; local and Keycloak provisioning paths. |
| Publish developer API catalogue metadata and onboarding states. | Target | Tracked under API platform backlog. |

## FR-2 Consent And SCA Lifecycle

| Requirement | Status | Evidence |
|---|---|---|
| Create, read, authorize, revoke, expire, and validate consent scopes. | Implemented baseline | Versioned OpenAPI `/internal/sca/consent*`; consent lifecycle tests. |
| Enforce consent-bound access for Open Finance resources. | Partial | AISP account endpoint boundary exists; full BaaS provider consent decision integration remains target. |
| Support re-authentication and revocation signaling. | Implemented baseline | Consent state model and API contract. |
| Persist consent in MongoDB with indexes and retention policy. | Backlog | `docs/gap_todo_v4.md`. |

## FR-3 Open Finance Resource APIs

| Requirement | Status | Evidence |
|---|---|---|
| Expose `GET /open-banking/v3.1/aisp/accounts`. | Implemented baseline / in-flight code slice | Cognitive account use-case boundary and OpenAPI contract. |
| Expose balances and transactions APIs. | Target | OpenAPI target and BaaS provider LLD. |
| Expose loan, schedule, payoff quote, and credit-offer APIs through BaaS provider ACL. | Target | BaaS provider integration system design and LLD. |
| Return standards-aligned response envelopes, errors, links, and metadata. | Partial | OpenAPI baseline; error model hardening remains backlog. |

## FR-4 Payment Initiation And Mediator

| Requirement | Status | Evidence |
|---|---|---|
| Create payment consent and submit domestic payment through PISP routes. | Target | API anatomy and BaaS provider integration design. |
| Use mediator/outbox for state-changing payment commands before BaaS provider side effects. | Target scaffold | Mediator module and gap backlog. |
| Support idempotency, retry, compensation, and status query. | Backlog | Gap backlog and BaaS provider LLD. |

## FR-5 BaaS provider Anti-Corruption Integration

| Requirement | Status | Evidence |
|---|---|---|
| Keep OPF controllers/use cases isolated from BaaS provider clients. | Partial and improving | First ACL account-query slice uses controller -> primary port -> service -> outbound ports. |
| Provide typed ACL ports for account, loan, payment, entitlement, risk, and audit. | Partial | `BaaSProviderAccountPort`, `SilverCopyAccountPort`, and `AclAuditPort` implemented; loan/payment/entitlement/risk ports remain target. |
| Translate BaaS provider internal identifiers and payloads into OPF domain models. | Partial | `ProviderAccount` maps account ID, provider reference, account type, currency, source timestamp, and silver-copy flag. |
| Replace remaining placeholder provider adapter responses with typed BaaS provider adapters. | Partial | Account query is typed through `BaaSProviderAdapter.fetchAccount`; loan, payment, entitlement, and risk adapters remain target-state. |

## FR-6 Agentive SDLC And Governance

| Requirement | Status | Evidence |
|---|---|---|
| Run PRD/BRD-to-production workflow across Agent1-Agent10. | Implemented baseline | `SdlcArchitectureWorkflow` and workflow tests. |
| Generate traceability, business architecture, HLD/LLD, data, SRE, DevSecOps, compliance, ADR, TDD, Slack, Jira, Confluence, and memory-update outputs. | Implemented baseline as workflow activities | `docs/agentive_sdlc_workflow_v4.md`; tests. |
| Keep Slack informational and Jira as HITL approval ledger. | Designed baseline | RACI, CAB, SDLC workflow docs. |
| Publish approved documentation packs to Confluence. | Target adapter | Workflow activity contract and governance docs. |

## FR-7 Documentation And Evidence

| Requirement | Status | Evidence |
|---|---|---|
| Maintain HLD, LLD, CAB, ARB, RACI, FR, NFR, ADR, gap, delivery, data, and deployment docs. | Implemented baseline | Master README index and document set. |
| Render PlantUML diagrams to SVG and PNG. | Implemented baseline | `docs/diagrams/README.md` and rendered assets. |
| Enforce documentation and test evidence in CI. | Implemented baseline | `.github/workflows/change-evidence.yml` and `opf-devsecops-v4.yml`. |

## FR-8 Agent Economy And Prompt Optimization

| Requirement | Status | Evidence |
|---|---|---|
| Estimate draft architecture package cost by Agent-FTE role and model tier. | Implemented documentation baseline | `docs/agent_economics_v4.md`. |
| Enforce Agent-FTE token and budget gates before model execution. | Implemented baseline | `FteCostOptimizer`; tests. |
| Calculate model-tier inference cost from token usage. | Implemented baseline | `AiEconomicsCalculator`; tests. |
| Add prompt optimization as replicated harness/gateway policy rather than a central optimizer LLM. | Target | ADR-0004 and Agent Economics design. |
| Reuse approved repeated AI intents before model routing through semantic cache gate. | Implemented baseline | `SemanticCacheGate`; `SemanticCachePolicy`; `DeterministicEmbeddingGenerator`; semantic-cache tests. |
| Persist actual token telemetry by Agent-FTE, model route, workflow ID, W3C trace, epoch, and Jira epic. | Backlog | Agent Economy backlog. |

## FR-9 Probabilistic-To-Deterministic Sandwich Control

| Requirement | Status | Evidence |
|---|---|---|
| Convert model output into accepted, deterministic fallback, or HITL-required outcome before memory persistence. | Implemented baseline | `ModelAgnosticHarness`; `ProbabilisticToDeterministicSandwich`; unit tests. |
| Reject fallback and HITL responses from semantic-cache write-back. | Implemented baseline | `SemanticCacheGate`; `ModelAgnosticHarnessSemanticCacheTest`; `SemanticCacheGateTest`. |
| Render HLD and sequence views for the sandwich model. | Implemented baseline | `Probabilistic_Deterministic_Sandwich_Model_v4` and `Probabilistic_Deterministic_Sandwich_Sequence_v4`. |
| Enforce OpenAPI/MCP schema, policy-as-code, real confidence telemetry, and side-effect thresholds through the sandwich analyzer. | Backlog hardening | Gap backlog and AI-native communication bible. |

## FR-10 Use-Case Exception Paths

| Requirement | Status | Evidence |
|---|---|---|
| Maintain a technical and business exception catalogue across TPP/consent, AISP resources, loans, payments, and agentive SDLC. | Documentation baseline | `docs/use_case_exception_paths_v4.md`; CEC/HLD slides 27-34. |
| Define deterministic handling paths for proof failure, revoked consent, stale silver copy, provider timeout, payment idempotency ambiguity, and AI memory/HITL failures. | Documentation baseline | HLD, BaaS provider integration design, and exception-path document. |
| Add negative tests for each exception catalogue row before promoting the relevant domain slice. | Backlog hardening | Exception-path backlog implications; CI/CD gate target. |
