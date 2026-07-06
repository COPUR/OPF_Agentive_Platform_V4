# ADR-0004: Govern Agent Economics And Prompt Optimization

## Status
Accepted

## Context

OPF_Agentive_Platform_V4 uses Agent-FTE workflows to generate architecture, documentation, DevSecOps, compliance, and delivery evidence. This creates a new economic unit: agent decision complexity. A single Jira story can trigger multiple agents, model calls, memory reads, diagram generation, scans, Slack summaries, HITL approvals, and Confluence publication.

The platform needs prompt optimization, model routing, token budgets, and cost telemetry. However, placing a single prompt optimizer LLM in the mandatory runtime path would create a single point of failure and a new cost-amplification point.

## Decision

Prompt optimization will be implemented as a replicated, model-agnostic harness capability and gateway policy, not as one central synchronous LLM provider.

The economics control loop will:

- Estimate cost before execution.
- Route work through deterministic logic, semantic cache, small/local models, foundational models, or HITL.
- Enforce Agent-FTE token budgets and spend caps.
- Attribute cost to agent role, workflow ID, W3C trace context, epoch fields, Jira epic, and artifact.
- Persist approved economics evidence for CAB/ARB review.

Agent5 `CODE_AUDIT_TELEMETRY` owns economics telemetry and DORA feedback. Agent7 `DEVSECOPS_ARCHITECT` owns deployment policy gates. Agent3 `COMPLIANCE_VALIDATION` owns AI safety and compliance checks. Agent4 `STAKEHOLDER_SIGNOFF` owns Jira HITL routing. The Front Deployed Engineer remains accountable for regulated approval.

## Consequences

Positive:

- Avoids a central prompt optimizer single point of failure.
- Keeps model routing and budget enforcement model-agnostic.
- Allows graceful degradation when optimization is unavailable.
- Creates measurable cost-per-artifact and quality-adjusted ROI.
- Gives CEC, ARB, CAB, finance, and risk a shared Agent Economy language.

Trade-offs:

- Requires telemetry at model-client, memory, retrieval, and tool-call boundaries.
- Requires atomic budget updates to prevent concurrent overspend.
- Requires policy governance so optimization does not remove security or compliance context.
- Requires additional CI evidence to prove diagrams, docs, prompts, budgets, and approvals stay synchronized.

## Implementation Guidance

- Add a stateless `PromptOptimizationPolicy` or equivalent route planner inside the model-agnostic harness.
- Keep baseline prompt templates locally available so the platform can continue in degraded mode.
- Fail closed for regulated side effects when optimizer, budget, policy, or approval state is missing.
- Fail soft for low-risk drafting by using default budgets and deterministic templates.
- Record prompt estimate, actual tokens, route, cache decision, model tier, and approval state per W3C trace.

## Related Artifacts

- [Agent Economics And Investment Model](../agent_economics_v4.md)
- [Agent Economy Control Loop](../diagrams/rendered/Agent_Economy_Control_Loop_v4.svg)
- [CEC Investment Strategy](../diagrams/rendered/CEC_Agentive_Investment_Strategy_v4.svg)
- [Agent-FTE RACI Matrix](../agent_fte_raci_matrix_v4.md)
- [Non-Functional Requirements](../non_functional_requirements_v4.md)
