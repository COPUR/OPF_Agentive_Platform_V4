# Agent Economics And Investment Model V4
**Project:** OPF_Agentive_Platform_V4
**Status:** Architecture baseline and CEC investment narrative

This document defines how OPF_Agentive_Platform_V4 should govern Agent-FTE cost, token consumption, prompt optimization, benefits, ROI, and operating controls. It distinguishes current code capability from the production target so CEC, ARB, CAB, finance, risk, compliance, and engineering can make a funding decision without confusing a prototype economics baseline with a production FinOps model.

## 1. Executive Answer

The project should move toward a governed Agent Economy, not uncontrolled agent autonomy. The economic control point should be the model-agnostic harness and Agent-FTE operating model:

- Budget every Agent-FTE by workflow, trace, Jira epic, and approval gate.
- Route work through deterministic code, cached answers, small local models, and foundational models in that order.
- Treat prompt optimization as a replicated policy capability, not as one central prompt optimizer agent that every runtime path must call.
- Keep token spend, cycle time, rework avoided, evidence reuse, and risk reduction as measured portfolio metrics.

## 2. Prompt Optimizer Decision

Do not introduce a single synchronous "prompt optimizer LLM provider" as a mandatory runtime hop. That would become a single point of failure and could also become a single point of cost amplification.

Recommended pattern:

| Concern | Recommended Design | SPOF Control |
|---|---|---|
| Prompt compression | Stateless `PromptOptimizationPolicy` capability inside the harness or gateway policy layer. | Multiple replicas; default templates available locally. |
| Model routing | Deterministic route planner chooses rule, cache, SLM, foundational model, or HITL. | If optimizer is unavailable, fall back to default budget policy. |
| Cost estimate | Pre-flight token estimate per agent, task, and model tier. | Estimate can fail closed for high-risk workflows and fail soft for low-risk drafting. |
| Quality control | Prompt linting, context ranking, and output schema checks. | No side effects until policy, schema, and HITL gates pass. |
| Memory optimization | Summarize or freeze memory before retrieval. | Long-term memory writes remain trust-scored and auditable. |

Ownership: Agent5 `CODE_AUDIT_TELEMETRY` owns token telemetry and economics feedback. Agent7 `DEVSECOPS_ARCHITECT` owns deployment and policy gates. Agent3 `COMPLIANCE_VALIDATION` owns safety controls. The Front Deployed Engineer remains accountable for HITL approval.

## 3. Cost Formula

The production FinOps formula should be:

```text
Agent workflow cost =
  model input tokens / 1,000,000 * input rate
+ model output tokens / 1,000,000 * output rate
+ guardrail and DLP model cost
+ retrieval and embedding cost
+ tool/API execution cost
+ infrastructure cost
+ human approval cost
+ rework cost
```

The current code has two relevant baselines:

- `AiEconomicsCalculator` calculates monetary cost using `AiModelTier` rates.
- `FteCostOptimizer` authorizes and consumes Agent-FTE budget by inferred task complexity.

The current model is a useful baseline. `SemanticCacheGate` now adds executable hit/miss/stale/write telemetry in local mode, but production hardening still requires real token metering from model responses, atomic budget consumption, per-trace cost attribution, route-level latency, persisted cache hit rate, concurrency controls, and policy-backed model routing.

## 4. Draft Package Planning Estimate

The table below is a planning estimate for producing one executive-to-HLD draft package: PRD/BRD interpretation, HLD/LLD, ADRs, diagrams, DevSecOps evidence, RACI, and presentation updates. It uses the local `AiModelTier` rates in code, not a vendor price sheet. Replace these assumptions with telemetry once the harness records real prompt, completion, guardrail, retrieval, and tool tokens.

| Agent-FTE | Role | Estimated Input Tokens | Estimated Output Tokens | Planned Route | Estimated Model Cost |
|---|---:|---:|---:|---|---:|
| Agent1 | `AUTONOMOUS_INGESTION` | 80,000 | 10,000 | `FAST_SLM` | 0.0550 |
| Agent2 | `TOPOLOGY_SYNTHESIS` | 120,000 | 30,000 | `FOUNDATIONAL_LLM` | 0.8100 |
| Agent3 | `COMPLIANCE_VALIDATION` | 90,000 | 18,000 | `FOUNDATIONAL_LLM` | 0.5400 |
| Agent4 | `STAKEHOLDER_SIGNOFF` | 50,000 | 12,000 | `FAST_SLM` | 0.0430 |
| Agent5 | `CODE_AUDIT_TELEMETRY` | 70,000 | 12,000 | `FAST_SLM` | 0.0530 |
| Agent6 | `OPF_MICROSERVICE_ARCHITECT` | 160,000 | 45,000 | `FOUNDATIONAL_LLM` | 1.1550 |
| Agent7 | `DEVSECOPS_ARCHITECT` | 120,000 | 35,000 | `FOUNDATIONAL_LLM` | 0.8850 |
| Agent8 | `DATA_ARCHITECT` | 110,000 | 30,000 | `FOUNDATIONAL_LLM` | 0.7800 |
| Agent9 | `SRE_ARCHITECT` | 95,000 | 25,000 | `FOUNDATIONAL_LLM` | 0.6600 |
| Agent10 | `BUSINESS_ARCHITECT` | 90,000 | 25,000 | `FOUNDATIONAL_LLM` | 0.6450 |
| **Subtotal** |  | **985,000** | **242,000** |  | **5.6260** |
| Guardrail/DLP pass | `SECURITY_DLP` | 1,227,000 combined | - | `SECURITY_DLP` | 0.2454 |
| **Planning total** |  |  |  |  | **5.8714** |

Interpretation: raw model inference for one drafted evidence package is not the main risk. The main risk is uncontrolled rework loops, repeated full-repo context loading, model escalation for simple tasks, and unbounded agent-to-agent fan-out.

## 5. Agent Economy Controls

| Control | Metric | Owner | Target Behavior |
|---|---|---|---|
| Pre-flight budget | Estimated tokens and cost by agent and Jira epic | Agent5 | Block or route to HITL before expensive execution. |
| Model cascade | Percentage routed to deterministic, cache, SLM, foundational model, HITL | Agent5, Agent7 | Use the cheapest safe route first. |
| Semantic cache | Hit rate, stale-hit rejection, privacy-safe reuse, write rejection | Agent5, Agent8 | Reduce repeated analysis cost without leaking regulated context; implemented baseline uses `SemanticCacheGate`, production target persists pgvector and trace telemetry. |
| Context budget | Prompt tokens, retrieved-memory tokens, tool-result tokens | Agent5 | Keep context scoped to the task and evidence links. |
| Quality gate | Rework rate, failed checks, hallucinated references | Agent3, Agent6 | Measure value, not just low spend. |
| Approval gate | HITL approval cycle time and exception count | Agent4 | Human accountability for irreversible or regulated actions. |
| Runtime budget | CPU, heap, queue depth, GC, model latency, TTFT | Agent7, Agent9 | Prevent AI workloads from starving regulated APIs. |

## 6. ROI Model

The platform should not claim unsupported ROI percentages. Use measured baselines:

```text
Monthly benefit =
  hours avoided in architecture/documentation/review * blended hourly rate
+ rework avoided from earlier controls
+ audit evidence preparation hours avoided
+ incident cost avoided through stronger gates
+ delivery lead-time improvement value
- AI inference cost
- platform infrastructure cost
- human approval and governance cost
```

Useful ratios:

- **Cost per approved architecture package** = total AI/platform/human approval cost divided by approved packages.
- **Evidence reuse ratio** = reused diagrams, ADRs, tests, and controls divided by total evidence artifacts.
- **Quality-adjusted AI ROI** = benefit after rework and risk deductions divided by total Agent Economy cost.
- **Agent leverage** = approved outputs per Agent-FTE workflow, not raw messages produced.

## 7. 12-Factor, Clean Code, And JVM Fit Review

Current fit:

- Hexagonal direction exists in `cognitive-layer` account access: controller -> use case -> workflow port -> adapter.
- Agent-FTE catalogue, harness, memory, and economics are separated from the Open Finance controller path.
- Tests cover economics calculations, harness behavior, workflow routing, and catalogue roles.
- Configuration exists but is not yet consistently centralized across all modules.

Hardening required before high-load regulated operation:

- Replace placeholder identity resolution in `FetchAccountsService` with a verified principal extracted from JWT/resource-server context.
- Replace `System.out` economics logging with structured logging and trace-linked audit events.
- Make Agent-FTE budget consumption atomic to prevent concurrent overspend.
- Add timeout, retry, circuit breaker, bulkhead, and backpressure policies to outbound adapters and Temporal activity boundaries.
- Add JVM/container guidance per microservice: heap ratio, CPU limits, virtual-thread usage policy, GC selection, queue bounds, and graceful shutdown.
- Add OpenTelemetry metrics for token usage, model latency, queue depth, request latency, error rate, and GC pressure.
- Ensure memory writes are sanitized, classified, trust-scored, and retention-bound before persistence.

## 8. External Market And Regulatory Context

- CBUAE Open Finance creates a regulated API and consent-driven ecosystem, so architecture evidence, identity proofing, and API controls are not optional implementation details.
- Open Finance UAE standards align the security profile with FAPI 2.0 and include sender-constrained tokens, mTLS, short-lived access tokens, private key JWT, signed request objects, and FAPI interaction IDs.
- FSB highlights that AI can improve efficiency and compliance, but can amplify third-party dependency, cyber, model-risk, governance, fraud, and disinformation risks.
- McKinsey's 2025 AI survey shows broad AI usage and agent experimentation, while enterprise-scale value capture remains uneven.
- Deloitte frames agentic AI in banking as a practical way to target high-impact workflows without large-scale system replacement.
- BCBS identifies APIs, AI/ML, cloud, and digitally enabled suppliers as part of the wider digitalisation of banking, with both benefits and supervisory implications.

## 9. Investment Thesis

The investment is justified when the platform becomes a repeatable control factory:

- Faster Open Finance delivery without bypassing regulated evidence.
- Lower repeated architecture, documentation, and review effort.
- Better governance through traceable ADRs, C4/UML diagrams, tests, scans, Jira approvals, and Confluence publication.
- Safer AI adoption because agents are identity-bound, budget-bound, memory-scoped, and HITL-gated.
- Lower operating risk because cost, resilience, and compliance signals are measured per workflow and per Agent-FTE.

## 10. Required Next Actions

1. Implement token telemetry at the model client boundary and persist it with W3C trace context and epoch fields.
2. Introduce prompt optimization as a stateless harness policy with fallback templates, not a central blocking LLM.
3. Add atomic budget consumption and per-agent daily/monthly spend caps.
4. Add JVM high-load guidance to HLD/LLD templates and CI checks.
5. Add SLOs for AI latency, model-route cost, semantic-cache hit/stale/write-rejection rate, and approval cycle time.
6. Connect Agent Economy metrics to CAB/ARB evidence and DORA dashboards.
