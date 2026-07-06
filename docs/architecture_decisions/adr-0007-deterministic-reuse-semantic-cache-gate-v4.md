# ADR-0007: Deterministic Reuse / Semantic Cache Gate

## Status
Accepted

## Date
2026-07-06

## Owners
Agent5 `CODE_AUDIT_TELEMETRY`, Agent8 `DATA_ARCHITECT`, Agent3 `COMPLIANCE_VALIDATION`, Front Deployed Engineer

## Context
OPF_Agentive_Platform_V4 uses model-agnostic agents for repeated architecture, compliance, data, DevSecOps, and evidence-generation tasks. Without deterministic reuse, repeated prompts can create unnecessary token spend, latency, and workload amplification. However, caching model output in a regulated LFI context can leak scoped data, replay stale information, or preserve unsafe fallback/HITL outputs unless the cache is governed as a security boundary.

## Options Considered

| Option | Outcome |
|---|---|
| Keep semantic cache only as an infrastructure target. | Rejected. It leaves model routing cost and safety behavior implicit. |
| Put cache lookup inside an LLM provider adapter. | Rejected. It couples reuse to one model route and weakens model agnosticism. |
| Add a first-class deterministic reuse gate before model routing. | Accepted. It makes cache reuse visible, testable, privacy-scoped, and telemetry-backed. |

## Decision
Implement semantic-cache reuse as a first-class gate between AI Security screening and model routing.

The baseline implementation is:

- `SemanticCacheGate`
- `SemanticCachePolicy`
- `SemanticCacheKey`
- `EmbeddingGeneratorPort`
- `DeterministicEmbeddingGenerator`
- `SemanticCacheStorePort`
- `InMemorySemanticCacheStore`
- `SemanticCacheTelemetryPort`
- `InMemorySemanticCacheTelemetry`

The gate must:

- Normalize prompts after sanitizer and AI Security policy screening.
- Build route-aware, privacy-aware cache keys.
- Partition regulated tokenized prompts by session.
- Block side-effect intents from cache reuse.
- Generate embeddings before nearest-neighbor lookup.
- Require freshness and similarity checks before HIT.
- Emit HIT, MISS, STALE, BYPASS, PRIVACY_BLOCKED, WRITE_REJECTED, and STORED telemetry.
- Reject deterministic fallback and HITL responses from write-back.
- Keep `pgvector` as the production persistence adapter target behind `SemanticCacheStorePort`.

## Consequences

Positive:

- Reduces repeated model calls while preserving model-provider independence.
- Makes Agent Economy cache metrics visible before CEC/ARB/CAB review.
- Prevents unsafe cache poisoning by rejecting fallback and HITL outputs.
- Keeps privacy scope explicit for regulated prompt content.
- Adds a clean hexagonal seam for future `pgvector` persistence.

Trade-offs:

- The current local adapter is in-memory and not distributed.
- Production still needs a `pgvector` adapter, persistent telemetry, and retention policy.
- Embedding quality is deterministic/local for tests and must be replaced or tuned for production semantics.
- Cache admission must remain aligned with AI Security, consent, and side-effect classification policies.

## Security, Compliance, Resilience, And Data Impacts

- Side-effect prompts fail closed for cache reuse.
- Regulated tokenized prompts are session-private.
- Cache decisions become auditable evidence.
- Stale answers are rejected instead of silently reused.
- Incident response can freeze cache write-back through the same memory-governance path.

## Test And CI Evidence

- `mvn -pl ai-patterns test -Dtest=SemanticCacheGateTest,ModelAgnosticHarnessSemanticCacheTest,ModelAgnosticHarnessTest,ProbabilisticToDeterministicSandwichTest`
- `mvn -pl ai-patterns test`
- `java -jar plantuml.jar -checkonly docs/diagrams/semantic_cache_gate_component_v4.puml docs/diagrams/semantic_cache_route_sequence_v4.puml`

## Documentation And Diagrams

- [AI-Native MCP Agent Communication](../ai-native.md)
- [High-Level Design](../hld_document_v4.md)
- [Low-Level Design](../lld_document_v4.md)
- [Data Architecture](../data_architecture_v4.md)
- [Agent Economics](../agent_economics_v4.md)
- [Semantic Cache Gate Component](../diagrams/rendered/Semantic_Cache_Gate_Component_v4.svg)
- [Semantic Cache Route Sequence](../diagrams/rendered/Semantic_Cache_Route_Sequence_v4.svg)
