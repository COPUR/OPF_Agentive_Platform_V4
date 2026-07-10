# Non-Functional Requirements V4

This document defines the non-functional requirement baseline for OPF_Agentive_Platform_V4. It is intentionally explicit about current maturity so leadership, ARB, CAB, risk, compliance, and engineering can distinguish implemented controls from target hardening.

## NFR-1 Security And Identity

| Requirement | Target | Current Status |
|---|---|---|
| OAuth2/OIDC resource-server gates for issuer, audience, scope, identity type, expiry, and client binding. | Fail-closed API authorization. | Implemented in identity-access with tests. |
| FAPI 2.0, DPoP, mTLS, and CAAP-aligned proofing at gateway and service mesh. | Regulated Open Finance production control. | Backlog/hardening. |
| Separate identities for TPP, LFI, customer, internal operator, and Agent-FTE. | Least privilege across human and agent principals. | Partial; Agent-FTE catalogue and identity profile baseline exist. |
| Secrets must be externalized through Vault/secret store. | No embedded production secrets. | Backlog for production adapters and manifests. |

## NFR-2 Privacy, Data Protection, And AI Safety

| Requirement | Target | Current Status |
|---|---|---|
| PII must not enter prompt context. | Raw EID, IBAN/account, email, phone, and amount data redacted or tokenized. | First-pass sanitizer implemented. |
| Memory writes must be sanitized, provenance-tagged, trust-scored, and auditable. | Long-term memory is a security boundary. | Partial; trust scoring and structured poisoning filters remain backlog. |
| Prompt-injection and context-poisoning defenses must apply at prompt, memory, tool, and output boundaries. | Defense beyond UI/API edge. | Designed; regression corpus remains backlog. |
| Probabilistic model output must pass deterministic exit before memory writes or side effects. | Accepted output, deterministic fallback, or HITL escalation. | Baseline implemented in `ModelAgnosticHarness` and `ProbabilisticToDeterministicSandwich`; schema/policy integration backlog. |
| Semantic cache reuse must be privacy-scoped, fresh, and side-effect safe. | Avoid inference cost without leaking regulated context or replaying unsafe outputs. | Baseline implemented with `SemanticCacheGate`; pgvector adapter, persisted telemetry, and trust scoring remain hardening. |
| AI-native changes must review both canonical bibles. | Strategic principles and runtime communication controls remain aligned. | Delivery standard and ADR-0005 baseline. |

## NFR-3 Resilience And Availability

| Requirement | Target | Current Status |
|---|---|---|
| Durable workflow execution for long-running agent and banking flows. | Temporal-backed recovery across pod restarts. | Temporal workflow baseline exists. |
| Payment and BaaS provider write paths use idempotency, outbox, retry, DLQ, and compensation. | No duplicate or lost regulated side effects. | Target/backlog. |
| Gateway, Kafka, Temporal, MongoDB, Postgres, and BaaS provider failure modes have runbooks. | CAB-ready operational recovery. | Backlog. |
| Mesh containment and deterministic agent kill switch. | Revoke identity, stop runtime, freeze memory, sever events. | Designed requirement; implementation backlog. |
| Use-case exception paths have negative tests, owner routing, and recovery evidence. | Proof failure, revoked consent, stale silver copy, provider timeout, payment ambiguity, and AI memory/HITL failures are handled predictably. | Documentation baseline in `docs/use_case_exception_paths_v4.md`; implementation backlog. |

## NFR-4 Observability And Traceability

| Requirement | Target | Current Status |
|---|---|---|
| W3C trace context with `traceparent`, `tracestate`, `epochSeconds`, `epochMillis`, and `occurredAt`. | Cross-tool audit spine. | Designed and workflow-prompted baseline. |
| OpenTelemetry across gateway, cognitive, mediator, identity, ACL, and agent workflows. | End-to-end traces and metrics. | Backlog. |
| Structured audit events for consent, TPP admission, security decisions, agent actions, and admin overrides. | Audit-grade evidence. | Partial; TPP/consent evidence baseline exists. |
| Exception evidence records include trace, epoch, owner, policy result, user-safe response, and recovery state. | Exceptions are replayable and CAB/ARB-reviewable. | Documentation baseline; telemetry persistence backlog. |
| SLO/SLI and DORA metrics for platform, agent, and OPF microservices. | Operational excellence and ROI tracking. | Designed; Agent5/Agent9 ownership assigned. |

## NFR-5 Performance, Scalability, And Economics

| Requirement | Target | Current Status |
|---|---|---|
| Separate transactional services from agent/AI workloads. | Core APIs are not starved by model or memory load. | Architecture baseline exists. |
| Semantic caching for repeated intents. | Reduce inference latency and cost. | Implemented baseline in `ai-patterns` with cache-key policy, deterministic embeddings, privacy scope, freshness checks, and telemetry; production pgvector adapter backlog. |
| Token budgets and cost controls per Agent-FTE. | Prevent runaway LLM spend. | `FteCostOptimizer` baseline implemented. |
| Prompt optimization must be a replicated harness/gateway policy, not a central synchronous LLM dependency. | Avoid prompt optimizer single point of failure and cost amplification. | ADR-0004 accepted; implementation backlog. |
| Actual token telemetry must be attributed by Agent-FTE, workflow ID, W3C trace, epoch, Jira epic, and model route. | Quality-adjusted FinOps and CEC ROI measurement. | `AiEconomicsCalculator` baseline exists; telemetry integration backlog. |
| Capacity sizing per OPF microservice using Nebras/HITL estimates. | T-shirt sizing and JVM guidance in HLD/LLD. | Agent9 target operating model. |
| JVM/container configuration must be explicit per service class. | Prevent AI workloads from starving regulated Open Finance APIs. | Architecture Quality Review baseline; implementation backlog. |

## NFR-6 Maintainability And Delivery

| Requirement | Target | Current Status |
|---|---|---|
| Java/Spring services follow hexagonal DDD boundaries. | Domain logic isolated from frameworks and adapters. | In progress; ports/use-case patterns established in cognitive, identity, and ACL account-query slices. |
| Behavior changes use TDD. | Tests precede production change and coverage is measurable. | Delivery standard, evidence verifier, and JaCoCo 86% gates exist for `cognitive-layer`, `anti-corruption-layer`, and `opf-nebras-java-sdk`. |
| Coverage-gated modules stay above 86% instruction coverage. | Prevents architecture claims from drifting away from executable evidence. | Current measurements: cognitive 96.69%, ACL 87.40%, SDK 95.45%; rollout to remaining modules is backlog. |
| Architecture decisions are captured as ADRs. | Decision history is auditable. | ADR registry baseline exists. |
| PlantUML diagrams and renders remain synchronized. | Docs and visuals do not drift. | SVG and PNG regeneration baseline exists. |
| CODEX, ARB/CAB, HLD, LLD, integration, data, and ACL docs reference relevant current diagrams. | Architecture evidence is consumable by CEC and engineering. | Updated diagram catalogue and documentation baseline. |

## NFR-7 Compliance And Governance

| Requirement | Target | Current Status |
|---|---|---|
| CAB/ARB evidence packs generated from tests, scans, docs, diagrams, approvals, and traceability. | Board-ready release evidence. | CI design baseline exists; production publishing target. |
| Jira HITL approval required for irreversible actions. | Human accountability for regulated decisions. | RACI and SDLC workflow baseline exist. |
| Confluence receives approved documentation pack. | One published evidence source for stakeholders. | Target adapter; manifest/design baseline exists. |
