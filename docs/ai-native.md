# AI-Native MCP Agent Communication V4
**Project:** OPF_Agentive_Platform_V4
**Status:** Canonical runtime AI-native communication bible

This document defines how OPF_Agentive_Platform_V4 keeps agent communication model agnostic while using MCP tools, Agent-FTE harnesses, memory banks, Temporal workflows, HITL approval, and W3C evidence.

It is paired with [AI-Native Architecture Pillars Bible](ai-native-pillars.md), the strategic AI-native bible that defines the platform principles, workload constraints, cognitive security posture, model cascade strategy, graceful degradation stance, and AI economics direction.

![AI-Native Bible Governance](diagrams/rendered/AI_Native_Bible_Governance_v4.svg)

## Canonical Role

| Bible | Purpose | Governs |
|---|---|---|
| `docs/ai-native-pillars.md` | Strategic AI-native principles and investment logic. | Architecture thesis, workload constraints, cognitive security, model cascades, graceful degradation, human approval, and AI economics direction. |
| `docs/ai-native.md` | Runtime AI-native communication contract. | MCP tool calls, agent handoff envelopes, model routing, memory banks, HITL gates, W3C traceability, epoch evidence, and kill-switch behavior. |

![Model-Agnostic MCP Agent Communication](diagrams/rendered/Model_Agnostic_MCP_Agent_Communication_v4.svg)

![AI Security Control Plane](diagrams/rendered/AI_Security_Control_Plane_v4.svg)

![Probabilistic to Deterministic Sandwich Model](diagrams/rendered/Probabilistic_Deterministic_Sandwich_Model_v4.svg)

![Probabilistic to Deterministic Sandwich Sequence](diagrams/rendered/Probabilistic_Deterministic_Sandwich_Sequence_v4.svg)

![Semantic Cache Gate Component](diagrams/rendered/Semantic_Cache_Gate_Component_v4.svg)

![Semantic Cache Route Sequence](diagrams/rendered/Semantic_Cache_Route_Sequence_v4.svg)

## 1. Purpose

The platform must not be coupled to one LLM provider, one desktop client, one prompt format, or one agent runtime. MCP is the external tool interface; the harness is the trust boundary. Agents can be backed by local SLMs, internal foundational LLMs, hosted private models, vendor models, deterministic rules, semantic cache, or HITL fallback as long as every interaction follows the same envelope, policy, traceability, and memory rules.

## 2. Architecture Principles

- **Model providers are replaceable.** A provider is a route selected by policy, not an architectural dependency.
- **MCP exposes capabilities, not trust.** MCP tool discovery and JSON-RPC invocation do not authorize side effects by themselves.
- **AI Security is explicit.** Prompt injection, jailbreaks, streaming DLP, context poisoning, tool allow-lists, schema validation, compliance checks, and HITL escalation run before model execution, memory writes, and regulated side effects.
- **Probabilistic reasoning is sandwiched by deterministic contracts.** Model output is only a signal until deterministic admission, schema, policy, confidence, memory-trust, side-effect, and evidence gates convert it into `ACCEPTED`, `DEGRADED_TO_DETERMINISTIC_RULE`, or `HITL_REQUIRED`.
- **The harness owns control.** `FteHarnessCoordinator`, gateway policy, model routing, budget checks, sanitizer, memory policy, and Jira HITL gates decide whether a tool call can execute.
- **Agents use structured handoffs.** Agent-to-agent communication uses typed task envelopes, evidence links, trace IDs, allowed tools, budgets, and stop conditions instead of raw prompt relay.
- **Memory is a regulated boundary.** Tool results, chat history, retrieved context, and generated artifacts are untrusted until classified, sanitized, provenance-tagged, trust-scored, and approved where required.
- **Deterministic reuse is explicit.** Semantic cache reuse is a gate between AI Security and model routing, not a hidden model-router optimization. It must record HIT, MISS, STALE, BYPASS, WRITE_REJECTED, and STORED decisions.
- **Every event is traceable.** MCP calls, model routes, memory reads/writes, Temporal activities, Slack summaries, Jira approvals, Confluence publication, and CI/CD outputs carry W3C trace context plus epoch fields.
- **Side effects fail closed.** If identity, consent, budget, schema, DLP, route policy, approval, or trace context is missing, regulated side effects stop and route to HITL.

## 3. Reference Runtime

| Runtime Boundary | Responsibility | Model-Agnostic Rule |
|---|---|---|
| MCP client | Calls tools from an agent, IDE, desktop, service, or workflow runtime. | Client may use any model or no model; it cannot bypass harness policy. |
| MCP server | Publishes OPF tool contracts and receives tool invocations. | Tool schemas are stable across model providers. |
| Agent gateway / harness policy | Validates identity, scopes context, checks budget, blocks prompt/tool attacks, and classifies side effects. | Policy runs before model/provider-specific logic. |
| Deterministic reuse / semantic cache gate | Checks previously approved responses using cache-key policy, embedding generation, privacy partitioning, freshness, and telemetry before model routing. | Cache HIT is a deterministic route; MISS/STALE/BYPASS flows to model routing. |
| Model router | Selects deterministic rule, SLM, foundational LLM, vendor model, or HITL after deterministic reuse has failed or been bypassed. | Route is recorded as metadata; downstream contracts stay unchanged. |
| Temporal workflow | Executes durable Agent-FTE activities with replay-safe side effects. | Workflow state stores normalized envelopes, not provider transcripts. |
| Agent-FTE workforce | Agent1-Agent10 perform ingestion, topology, compliance, signoff, telemetry, OPF microservice design, DevSecOps, data, SRE, and business architecture tasks. | Agents consume typed context and produce typed evidence regardless of model backend. |
| Memory bank | Stores approved session memory, reusable patterns, skill updates, token telemetry, and trace-linked context. | Write admission is sanitizer/trust/HITL driven, not model driven. |
| Evidence store | Keeps Jira, Slack, Confluence, CI/CD, ADR, diagram, and deployment evidence. | Evidence is keyed by trace and epoch fields. |

## 4. MCP Tool Call Envelope

Every MCP tool call that enters OPF should be normalized into a harness envelope before execution.

| Field | Required | Purpose |
|---|---:|---|
| `traceparent` | Yes | W3C trace context for cross-tool evidence and runtime correlation. |
| `tracestate` | Yes | Vendor/platform trace extensions without provider lock-in. |
| `epochSeconds` / `epochMillis` | Yes | Time-sortable audit evidence and replay correlation. |
| `agent.role` | Yes | Agent-FTE role such as `OPF_MICROSERVICE_ARCHITECT` or `DEVSECOPS_ARCHITECT`. |
| `agent.identity` | Yes | Resolved agent principal, not just a model or API key. |
| `mcp.server` | Yes | Server instance and environment that exposed the tool. |
| `mcp.tool.name` | Yes | Tool contract name, for example `nebras_initiate_consent`. |
| `tool.sideEffectClass` | Yes | `read`, `draft`, `approval_request`, `regulated_write`, or `external_execution`. |
| `model.route` | Yes | `deterministic`, `semantic_cache`, `local_slm`, `foundational_llm`, `vendor_model`, or `hitl`. |
| `memory.scope` | Yes | Allowed retrieval and write scope for the task. |
| `budget.limit` | Yes | Token/cost limit for the current agent, story, and workflow step. |
| `approval.gate` | Conditional | Jira approval key for regulated writes, deployments, exceptions, or memory skill updates. |
| `evidence.id` | Yes | Linkable evidence record for output, policy, and decision audit. |

## 5. Model Routing Ladder

| Route | Used For | Gate | Fallback |
|---|---|---|---|
| Deterministic rule | Known validation, schema checks, policy decisions, fixed templates. | No PII leakage; no model cost. | HITL for ambiguous or high-risk cases. |
| Semantic cache | Previously approved patterns, repeated HLD/LLD fragments, known answers. | `SemanticCacheGate` requires cache-key policy, embedding similarity, freshness, privacy scope, and no side-effect intent. | Local SLM or foundational LLM. |
| Local SLM | Summaries, low-risk drafting, classification, routing assistance. | Budget, DLP, output schema validation. | Deterministic template or HITL if confidence is low. |
| Foundational LLM | Complex architecture synthesis, trade-off analysis, executive narrative, code review reasoning. | Scoped context, prompt-injection controls, budget pre-check, output validation. | HITL with partial evidence. |
| Vendor/private model | Specialized reasoning or organization-approved provider capability. | Same policy envelope; provider-specific telemetry mapped back to the common contract. | Alternate model route or HITL. |
| HITL | Regulated approval, exception, deployment, memory skill promotion, uncertain side effect. | Jira approval ledger and Front Deployed Engineer accountability. | No automated side effect. |

## 5.1 Probabilistic-To-Deterministic Sandwich Model

The runtime uses a sandwich model to turn probabilistic AI output into deterministic banking behavior.

| Layer | Input | Deterministic Control | Output |
|---|---|---|---|
| Top slice: deterministic admission | User prompt, Jira/Confluence text, MCP tool call, retrieved memory, or event. | Typed envelope, traceparent, epoch, agent identity, side-effect class, schema, consent, RBAC, DLP, and budget gates. | Allowed bounded context or fail-closed stop. |
| Deterministic reuse gate | Sanitized and policy-safe prompt. | `SemanticCacheGate`, privacy partition, freshness, similarity threshold, and cache telemetry. | Approved deterministic response or route-to-model decision. |
| Middle: probabilistic reasoning | Bounded context and task. | Model routing, SLM/LLM reasoning, confidence score, rationale, and risk flags. | Probabilistic signal only; no side effect. |
| Bottom slice: deterministic exit | Probabilistic signal. | `ProbabilisticToDeterministicSandwich`, schema validation, confidence thresholds, memory-trust score, AI security policy, side-effect class, and HITL rules. | Accepted validated contract, degraded rule/template path, or HITL-required block. |
| Evidence and memory | Accepted, degraded, or blocked decision. | Trace, epoch, model route, confidence, policy result, approval status, and memory write policy. | Audit evidence and approved memory update, or frozen write. |

Production use must wire this baseline to concrete OpenAPI schemas, MCP tool schemas, policy-as-code, and model-route telemetry. No model response may directly create a BaaS provider call, deployment change, memory skill promotion, ADR approval, or Confluence publication without passing the deterministic exit slice.

Current code baseline: `ModelAgnosticHarness` sanitizes prompt/history, invokes `SemanticCacheGate` before model routing, invokes `AiModelClient` only on MISS/STALE/BYPASS, then invokes `ProbabilisticToDeterministicSandwich` after model inference and sanitization. Accepted output is returned, persisted, and offered for semantic-cache write-back; fallback and HITL outputs are not cached.

## 6. Agent-To-Agent Communication

Agents must not pass full chat transcripts to each other. They communicate through a structured task envelope:

```json
{
  "traceparent": "00-<trace-id>-<span-id>-01",
  "epochMillis": 1783248000000,
  "fromAgent": "BUSINESS_ARCHITECT",
  "toAgent": "OPF_MICROSERVICE_ARCHITECT",
  "taskType": "create_bounded_context_hld",
  "contextSummary": "Approved PRD scope, OPF API family, risks, assumptions",
  "evidenceRefs": ["JIRA-123", "ADR-0004", "confluence-page-id"],
  "allowedTools": ["read_architecture_docs", "render_puml", "create_tdd_plan"],
  "memoryScope": "opf-domain-design-approved",
  "budgetLimit": {"tokens": 120000, "cost": 1.20},
  "stopCondition": "HLD, LLD, test backlog, and gaps are produced or HITL is required"
}
```

This keeps the harness independent from the model provider and limits context amplification during multi-agent work.

## 7. MCP Policy Gates

| Gate | Applies Before | Required Behavior |
|---|---|---|
| Identity and role | Tool execution | Resolve the agent or human principal and allowed Agent-FTE role. |
| Scope and consent | OPF resource access or payment tool | Validate customer, TPP/LFI, consent, SCA, and API-family scope. |
| Prompt and tool security | Model call or tool call | Detect prompt injection, context poisoning, tool misuse, and unsafe instructions. |
| Data classification | Memory read/write and model prompt | Redact or tokenize EID, account, IBAN, phone, email, amount, and payment context. |
| Budget and rate | Model route or repeated tool call | Block or downgrade route before runaway token/tool amplification. |
| Schema validation | Tool input and output | Reject hallucinated fields and non-contract output. |
| Side-effect classification | Adapter invocation | Require Jira HITL for regulated writes, deployments, memory skill promotion, or exceptions. |
| Evidence creation | Every accepted action | Persist trace, epoch, route, policy result, output reference, and approval reference. |

## 8. Memory Bank Rules

Memory banks are not passive vector stores. They are governed state.

1. Classify the source: Jira, Slack, Confluence, code, diagram, model output, tool result, runtime telemetry, or user instruction.
2. Sanitize regulated data before embedding, summarization, or persistence.
3. Attach provenance: trace ID, epoch fields, source system ID, agent role, model route, and approval record.
4. Score trust: source authority, freshness, validation status, policy result, and conflicting evidence.
5. Persist only within the approved memory scope and retention class.
6. Freeze writes during incidents, identity revocation, DLP failures, or context-poisoning suspicion.
7. Promote reusable skills only after Agent5 telemetry proposal and Jira HITL approval.

## 9. Degradation And Kill-Switch Behavior

| Failure | Response |
|---|---|
| MCP server unavailable | Client receives tool-unavailable response; no direct OPF API bypass is allowed. |
| Model provider unavailable | Router falls back to deterministic rule, cache, alternate route, or HITL depending on side-effect class. |
| Budget exhausted | Tool call stops before execution and creates a Jira/HITL escalation if work is still required. |
| DLP or prompt-injection failure | Stop model/tool execution, preserve forensic evidence, and block memory writes. |
| Memory trust failure | Use task-local context only and require HITL before persistence. |
| Agent identity anomaly | Revoke identity, stop runtime, isolate event streams, freeze memory writes, and snapshot evidence. |

## 10. Implementation Backlog

- Implement a first-class `McpToolEnvelope` or equivalent harness DTO shared by MCP, Temporal, Agent-FTE, and evidence components.
- Wire `SemanticCacheGate` and `ProbabilisticToDeterministicSandwich` into MCP tool execution, model output validation, memory-write admission, and regulated side-effect gates.
- Add a production `pgvector` semantic-cache adapter and persist semantic-cache telemetry by trace, epoch, route, privacy scope, and Agent-FTE role.
- Capture real model input/output tokens, route, latency, cache status, and guardrail cost at the model-client boundary.
- Add policy-as-code checks for MCP tool side-effect classes and allowed Agent-FTE roles.
- Add memory trust scoring and incident-time memory freeze controls.
- Add model-route metrics and SLOs for deterministic, cache, SLM, foundational LLM, vendor model, and HITL paths.
- Add MCP contract tests proving that Claude Desktop, other MCP clients, local SLM clients, and deterministic test clients all use the same tool contract.
