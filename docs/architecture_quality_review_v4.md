# Architecture Quality Review V4
**Project:** OPF_Agentive_Platform_V4
**Scope:** 12-factor fit, clean code, hexagonal DDD, JVM resiliency, high-load readiness, and agent-economy controls

This review is intentionally direct. The repository has strong architecture direction and several implemented slices, but it is not yet a production-hardened regulated Open Finance runtime. The correct CEC message is: fund the platform as a governed architecture and evidence factory, then sequence hardening before production exposure.

## 1. Current Fit Summary

| Area | Current Fit | Evidence | Required Hardening |
|---|---|---|---|
| 12-factor configuration | Partial and improving | Spring profiles, externalized adapter properties, Maven modules, and ACL `opf.acl.resilience.*` properties for fallback and timeout behavior. | Centralize dependency/plugin versions, enforce env-driven secrets, remove placeholder credentials, and roll the same property discipline into all adapters. |
| Hexagonal DDD | Improving | `OpenFinanceController` -> `FetchAccountsUseCase` -> `OpenFinanceWorkflowPort`; identity-access ports/adapters; ACL `ProviderAccountAclController` -> `QueryProviderAccountUseCase` -> `ProviderAccountQueryService` -> `BaaSProviderAccountPort`/`SilverCopyAccountPort`/`AclAuditPort`. | Expand use-case, command, response, value-object, and repository-port patterns across mediator, remaining ACL slices, SDK, and identity slices. |
| Clean code | Partial and improving | Focused tests, clearer role names, typed ACL command/result/domain records, and structured ACL audit logging exist. | Replace remaining placeholder logic, generic `Map` responses, and mock adapters in production profiles. |
| JVM high-load resilience | Designed, not fully implemented | OpenShift manifests, Temporal/Kafka target, NFRs. | Add resource limits, heap policy, GC policy, queue bounds, virtual-thread policy, backpressure, and graceful shutdown tests. |
| AI economics | Baseline implemented | `AiEconomicsCalculator`, `FteCostOptimizer`, `SemanticCacheGate`, `AiModelTier`, tests. | Add real token telemetry, atomic budget updates, persisted route/cache metrics, and spend caps. |
| Agent-native safety | Designed, partially implemented | Agent-FTE RACI, memory sanitizer, harness, `SemanticCacheGate`, `ProbabilisticToDeterministicSandwich`, kill-switch requirements. | Add trust scoring, memory freeze, policy-as-code, gateway prompt/tool checks, pgvector adapter, and sandbox enforcement. |
| TDD coverage gate | Partial and improving | JaCoCo 0.8.15 enforces 86% instruction coverage for `cognitive-layer`, `anti-corruption-layer`, and `opf-nebras-java-sdk`. Current measurements: 96.69%, 87.40%, and 95.45%. | Add equivalent coverage gates for `ai-patterns`, `identity-access`, and `mediator-layer` after expanding tests for their Spring/Temporal/integration surfaces. |
| AI-native bible governance | Baseline established | `docs/ai-native-pillars.md`, `docs/ai-native.md`, ADR-0005, HLD/LLD references. | Keep CODEX, ARB/CAB, data, integration, ACL, and diagrams synchronized on each AI/agent change. |

## 2. 12-Factor Assessment

| Principle | Status | Notes |
|---|---|---|
| Codebase | Good | One repository with Maven modules and frontend/presentation surfaces. |
| Dependencies | Partial | Multiple modules use local dependency versions; parent dependency management should be consolidated. |
| Config | Partial | Some adapters use properties; secrets and endpoint configs need Vault/secret-store binding. |
| Backing services | Partial | Kafka, Temporal, MongoDB, Redis, Postgres, pgvector are modeled; production service contracts and failure modes need runbooks. |
| Build, release, run | Partial | CI/CD design exists; build artifact/version promotion needs stronger evidence manifests. |
| Processes | Partial | Spring services are mostly stateless; agent workflows and memory are correctly externalized in target design. |
| Port binding | Partial | Services expose HTTP; gateway route ownership still needs finalization. |
| Concurrency | Partial | Needs explicit thread pool, virtual-thread, Temporal worker, Kafka consumer, and HTTP client concurrency limits. |
| Disposability | Partial | Requires readiness/liveness, graceful shutdown, idempotent retries, and workflow resume tests. |
| Dev/prod parity | Partial | Sandbox exists; production secret, mesh, and policy parity remain backlog. |
| Logs | Partial and improving | ACL account-query path now uses structured provider/audit logs with trace and epoch fields; remaining modules still need log redaction tests and runtime sanitizer enforcement. |
| Admin processes | Partial | Agent memory/skill changes require Jira HITL and evidence, but runtime tooling remains target-state. |

## 3. Hexagonal DDD Findings

Strong patterns:

- Controller-to-use-case-to-port direction is established in the cognitive account access slice.
- Agent-FTE catalogue separates workforce configuration from runtime execution.
- Identity-access has meaningful security boundary code and tests.
- BaaS provider integration is documented as typed ACL ports and adapters.

Gaps:

- The ACL account-query slice now uses typed command/result/domain records and ports; this should be the template for future BaaS provider account, loan, payment, entitlement, and risk adapters.
- Some runtime responses are generic maps rather than domain/API response records.
- `FetchAccountsService` still resolves a placeholder user ID and should use a verified principal.
- Mediator remains scaffolded for outbox, saga, and persistence. ACL now has one executable account-query slice, while loan, payment, entitlement, risk, and persistence adapters remain target-state.
- Domain value objects for consent IDs, TPP IDs, interaction IDs, money, payment IDs, and source offsets need broader use.
- Repository ports and persistence adapters need typed documents/entities and indexes.

## 4. JVM And High-Load Resilience Guidance

Every OPF microservice HLD/LLD should include this minimum JVM profile:

| Concern | Guidance |
|---|---|
| Heap | Set `-XX:MaxRAMPercentage` per service class; do not let AI memory pressure starve transactional APIs. |
| GC | Use G1GC as baseline for transactional services; evaluate ZGC only where latency and heap size justify it. |
| Threads | Keep servlet/Netty, Kafka, Temporal worker, and virtual-thread pools explicitly bounded. |
| Backpressure | Add queue bounds, HTTP client timeouts, retry budgets, bulkheads, and circuit breakers. |
| Startup/shutdown | Configure readiness/liveness, pre-stop hooks, graceful shutdown, idempotent workflow/activity resume. |
| Observability | Export heap, GC pause, CPU throttling, queue depth, Temporal latency, Kafka lag, HTTP latency, and error-rate metrics. |
| Isolation | Keep core Open Finance APIs on separate node pools from agent/AI memory workloads. |

## 5. Agent Economy And Prompt Optimization Fit

The code has enough baseline to demonstrate the concept, but not enough for a production FinOps gate.

Current:

- `AiEconomicsCalculator` calculates cost from input/output tokens and model tier.
- `FteCostOptimizer` consumes Agent-FTE budget based on prompt-length complexity.
- Agent-FTE memory can store token consumption profile state.
- `ModelAgnosticHarness` now applies `SemanticCacheGate` before inference and deterministic sandwich exit behavior after inference: semantic-cache hit, accepted output, degraded deterministic fallback, or HITL-required system alert.

Required:

- Capture actual input/output tokens from model provider responses.
- Add per-agent and per-Jira-epic budget caps.
- Use atomic budget decrement to avoid race conditions.
- Record route decisions: rule, cache, SLM, foundational LLM, security model, HITL.
- Persist semantic-cache hit, miss, stale, bypass, write-rejected, and stored events with trace and epoch fields.
- Add prompt optimization as replicated harness policy, not a single synchronous optimizer.
- Add quality-adjusted ROI metrics so low token cost does not hide poor outputs or rework.

## 6. Immediate Engineering Actions

| Priority | Action | Owner |
|---|---|---|
| P0 | Replace placeholder user resolution in account access with JWT principal mapping. | Agent6, identity owner |
| P0 | Add atomic budget update and structured economics audit events. | Agent5 |
| P0 | Add prompt-route policy interface with deterministic fallback templates. | Agent5, Agent7 |
| P0 | Extend the sandwich analyzer from baseline heuristics to OpenAPI/MCP schema validation, policy-as-code, real confidence telemetry, and side-effect-specific thresholds. | Agent3, Agent6, Agent7 |
| P0 | Add timeouts, retry policies, circuit breakers, and queue bounds to outbound adapters. | Agent7, Agent9 |
| P1 | Centralize Maven dependency/plugin versions and Java version policy; keep JaCoCo on the Java-26-compatible toolchain. | Agent7 |
| P1 | Add JVM runbook and service-class sizing to HLD/LLD templates. | Agent6, Agent9 |
| P1 | Add OpenTelemetry and DORA/SLO dashboards for token spend and latency. | Agent5, Agent9 |
| P1 | Replace generic response maps with versioned Open Finance response DTOs. | Agent6 |
| P1 | Roll 86% coverage gates into `ai-patterns`, `identity-access`, and `mediator-layer` with focused domain/application tests before broad Spring-context tests. | Agent6, Agent7 |

## 7. CEC-Ready Position

The platform should be presented as a strong governed prototype and architecture factory with credible implementation slices. Production approval should depend on the hardening gates above, especially identity proofing, DPoP/mTLS, atomic economics, prompt/tool security, JVM isolation, observability, and operational runbooks.
