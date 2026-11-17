# Data Architecture
**Project:** OPF_Agentive_Platform_V4
**Version:** v4

This document defines the data topologies, persistence layers, and flow of state throughout the Agentive Open Finance Platform.

Data architecture is governed by the paired AI-native bibles: [AI-Native Architecture Pillars Bible](ai-native-pillars.md) for strategic workload and cognitive-security principles, and [AI-Native MCP Agent Communication Bible](ai-native.md) for memory, MCP, harness, traceability, epoch evidence, and kill-switch runtime rules.

![OPF Data Memory Lifecycle](diagrams/rendered/OPF_Data_Memory_Lifecycle_v4.svg)

## 1. Topologies & Persistence Layers

### 1.1 The "Memory Banks" (Agent State & Economics)
- **Engine**: MongoDB (Document).
- **Purpose**: Provides governed agent memory (`MongoMemoryBank.java`) for approved context, session state, reusable patterns, token telemetry, skill evidence, and Agent-FTE economics. This layer stores `SessionMemory` for long-running Temporal AI workflows and `AgentFteData` for `FteCostOptimizer`.
- **Synchronization**: Updated asynchronously via Kafka when transactions clear, or upon explicit Temporal workflow polling.
- **Admission Controls**: Writes must be sanitized, provenance-tagged, trust-scored, memory-scoped, retention-classified, and HITL-approved when they contain reusable skills, regulated evidence, or sensitive operational patterns.

### 1.2 The Semantic Cache
- **Implemented baseline**: `ModelAgnosticHarness` now calls `SemanticCacheGate` after sanitization and AI Security policy screening, before invoking `AiModelClient`. The gate applies `SemanticCachePolicy`, `EmbeddingGeneratorPort`, `SemanticCacheStorePort`, and `SemanticCacheTelemetryPort`.
- **Engine**: The current adapter is `InMemorySemanticCacheStore` for deterministic tests and local execution. PostgreSQL extended with `pgvector` remains the production persistence target and sandbox backing service.
- **Purpose**: Stores approved vector embeddings of natural-language intents and deterministic responses so repeated architecture, policy, and known-answer prompts can use `model.route=semantic_cache` instead of invoking an LLM.
- **Cache-key policy**: The cache key includes route, privacy scope, privacy partition, normalized intent, and SHA-256 key hash. Regulated prompts containing tokenized EID, account, IBAN, email, phone, or amount data are partitioned by session. Non-regulated approved architecture prompts can use the organization-approved partition.
- **Freshness and similarity**: Entries carry TTL/freshness metadata and are reused only when cosine similarity is at least `0.95` and the entry is fresh. Stale, miss, bypass, and write-rejected decisions are telemetry events, not silent fall-throughs.
- **Stored XSS & Context Poisoning Prevention**: To prevent malicious payloads from poisoning the vector space and manipulating future agent decisions, data must pass through AI Security, sanitizer, privacy scoping, side-effect blocking, and deterministic sandwich exit before write-back. Fallback and HITL responses are explicitly rejected from cache storage.
- **Flow**: Sanitized prompt -> AI Security policy -> `SemanticCacheGate` -> cache-key policy -> embedding generation -> scoped nearest-neighbor lookup -> HIT returns deterministic reuse; MISS/STALE/BYPASS routes to model; accepted sandwich output becomes a write-back candidate.

### 1.3 Identity & Party Data
- **Engine**: MongoDB (Document).
- **Purpose**: Target document store for party profiles, SCA consent objects, TPP admission applications, audit trails, and IdP provisioning metadata. Current consent and TPP flows are implemented behind repository ports with in-memory adapters pending MongoDB persistence.

### 1.4 Temporal State
- **Engine**: PostgreSQL.
- **Purpose**: Temporal automatically maintains the complete event history of every AI workflow. If a pod dies mid-reasoning, Temporal reinstantiates the workflow on another pod using this event sourcing DB.

## 2. CQRS & Event Sourcing
The platform strictly separates Read commands from Write operations using CQRS (Command Query Responsibility Segregation).

- **Queries (Reads)**: Hitting `GET /open-banking/v3.1/aisp/accounts` routes through the Gateway -> `OpenFinanceController` -> `FetchAccountsUseCase` -> `OpenFinanceWorkflowPort`. Silver-copy reads remain the Open Finance data optimization target; the semantic cache now exists as an AI/harness optimization path for repeated safe agent intents before model routing.
- **Commands (Writes)**: Hitting the target `POST /open-banking/v3.1/pisp/domestic-payments` route will enter the Cognitive Layer, validate consent/DPoP, and trigger the Mediator. The Mediator is expected to use the **Transactional Outbox Pattern**:
  1. It commits a `PAYMENT_PENDING` state to its local PostgreSQL DB.
  2. In the *same transaction*, it writes an event to a Kafka `outbox` table.
  3. A CDC (Change Data Capture) tool or polling publisher pushes this to the Kafka Broker.
  4. The ACL picks up the event, translates it, and executes the approved BaaS provider call.

### 2.1 Silver-Copy Synchronization Pattern Map

| Data Class | Synchronization Pattern | Required Controls |
|---|---|---|
| Consent and TPP admission | Event-carried state transfer with explicit revocation events | SCA status, scope, expiry, consent visibility, audit trail |
| Account, balance, transaction | CDC plus transactional outbox into CQRS read model | Source timestamp, source offset, freshness SLA, replay, idempotent consumer |
| Loan, installment, payoff quote | CDC/outbox into CQRS read model | Version or sequence, quote expiry, lineage, minimization metadata |
| Payment execution | Saga, idempotent consumer, status projection, reconciliation | Idempotency key, retry policy, compensation state, payment status history |
| Audit evidence | Event sourcing and append-only evidence log | W3C trace context, epoch, evidence hash, retention policy, immutable storage |

Silver copies are resilience and latency projections only. They must never become the source of record, and every projected field must be linked to consent scope, source lineage, freshness metadata, and an epoch-aware trace.

## 2.2 Data Component Implementation Matrix (V4)

| Data Domain | Production / Target Engine | Current V4 Implementation Status | Backlog Epic |
| :--- | :--- | :--- | :--- |
| Semantic Cache Store | PostgreSQL + `pgvector` (`semantic_cache_entries`) | `SemanticCacheGate` + `SemanticCachePolicy` + `DeterministicEmbeddingGenerator` + `InMemorySemanticCacheStore` + telemetry implemented | `#8` (`pgvector` adapter) |
| Agent Memory Bank | MongoDB `MongoMemoryBank` + admission gates | `MongoMemoryBank`, `AiDataSanitizer`, and `ProbabilisticToDeterministicSandwich` exit checks implemented | `#2` (trust scoring & freeze) |
| Consent & TPP Store | MongoDB typed `party_data` + indexes | Hexagonal ports with `InMemoryConsentRepository` / `InMemoryTppApplicationRepository`; `PartyDataMongoRepository` remains target typed conversion | `#3` |
| Payment Outbox & Silver Copy | PostgreSQL `transaction_outbox` + Kafka CDC + CQRS read model | `InMemorySilverCopyAccountAdapter` implemented for ACL account fallback; mediator outbox & CDC publisher remain open | `#5`, `#9` |

## 3. Data Sovereignty & PII Handling
Because AI models are non-deterministic, raw PII (Personally Identifiable Information) must never enter the prompt context window.
- **The Harness Layer**: Before any prompt is sent to the local Llama-3 model, a Java interface interceptor (`Agent3Scoper`) scans the payload.
- **Hashing**: Account Numbers, Emirates IDs (EID), and exact financial values are hashed using SHA-256 or replaced with tokenized variables (e.g., `[ACCOUNT_A]`). 
- **Reconstruction**: Once the LLM returns the logical intent (e.g., `EXECUTE_TRANSFER(source=[ACCOUNT_A])`), the deterministic Java layer reconstructs the actual payload using the tokens before sending it to the Mediator.
