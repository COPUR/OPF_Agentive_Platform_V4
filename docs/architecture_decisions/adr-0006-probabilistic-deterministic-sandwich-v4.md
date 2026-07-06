# ADR-0006: Probabilistic-To-Deterministic Sandwich Control

## Status
Accepted

## Date
2026-07-05

## Owners
Agent3 `COMPLIANCE_VALIDATION`, Agent6 `OPF_MICROSERVICE_ARCHITECT`, Agent7 `DEVSECOPS_ARCHITECT`, Front Deployed Engineer

## Context
OPF_Agentive_Platform_V4 uses model-agnostic agents, MCP tools, memory banks, and AI-assisted architecture workflows. Model output is probabilistic and cannot directly become a BaaS provider call, deployment action, memory write, Confluence publication, ADR approval, or CAB evidence.

The platform needs a repeatable control pattern that lets models reason while ensuring regulated outcomes remain deterministic, testable, traceable, and HITL-governed.

## Options Considered

| Option | Outcome |
|---|---|
| Let each agent decide whether output is safe. | Rejected. It makes safety inconsistent and model-dependent. |
| Put all uncertainty into manual review. | Rejected. It removes automation value and increases delivery latency. |
| Use deterministic admission and exit around probabilistic reasoning. | Accepted. It preserves AI reasoning while keeping side effects controlled. |

## Decision
Adopt the probabilistic-to-deterministic sandwich model:

1. Deterministic admission normalizes prompts, MCP tool calls, memory, and events into typed envelopes with traceparent, epoch, agent role, schema, consent, RBAC, budget, and side-effect classification.
2. Probabilistic reasoning may classify, synthesize, summarize, and score confidence, but its output is only a bounded signal.
3. Deterministic exit converts the signal into `ACCEPTED`, `DEGRADED_TO_DETERMINISTIC_RULE`, or `HITL_REQUIRED`.

The baseline implementation is `ProbabilisticToDeterministicSandwich`, integrated into `ModelAgnosticHarness` before response persistence. `SemanticCacheGate` now runs before model routing and offers only accepted sandwich output for cache write-back.

## Consequences

- Model output cannot directly perform regulated side effects.
- Low-confidence output degrades to deterministic fallback.
- Invalid output produces HITL-required system behavior.
- Evidence records must capture route, confidence, schema/policy result, side-effect class, trace, epoch, and approval status.
- Production hardening must add OpenAPI/MCP schema validation, policy-as-code, real confidence telemetry, trust-scored memory, and side-effect-specific thresholds.

## Security, Compliance, Resilience, And Data Impacts

- Reduces prompt-injection and hallucination blast radius by preventing direct execution.
- Supports CAB/ARB evidence through deterministic status and trace-linked policy results.
- Keeps memory writes sanitized and approval-aware.
- Enables graceful degradation to deterministic rules/templates when model confidence is insufficient.

## Test And CI Evidence

- `mvn -pl ai-patterns test -Dtest=ModelAgnosticHarnessTest,ProbabilisticToDeterministicSandwichTest`
- `mvn -pl ai-patterns test`
- `java -jar plantuml.jar -checkonly docs/diagrams/probabilistic_deterministic_sandwich_model_v4.puml docs/diagrams/probabilistic_deterministic_sandwich_sequence_v4.puml`

## Documentation And Diagrams

- [AI-Native MCP Agent Communication](../ai-native.md)
- [High-Level Design](../hld_document_v4.md)
- [Low-Level Design](../lld_document_v4.md)
- [API Definitions & AI Anatomy](../api_and_ai_anatomy_v4.md)
- [Probabilistic Sandwich Model](../diagrams/rendered/Probabilistic_Deterministic_Sandwich_Model_v4.svg)
- [Probabilistic Sandwich Sequence](../diagrams/rendered/Probabilistic_Deterministic_Sandwich_Sequence_v4.svg)
- [ADR-0007: Deterministic Reuse / Semantic Cache Gate](adr-0007-deterministic-reuse-semantic-cache-gate-v4.md)
