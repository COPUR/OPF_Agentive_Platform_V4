# ADR-0002: W3C Traceability As The OPF Evidence Spine

## Status

Accepted

## Date

2026-07-05

## Owner

Agent1 `AUTONOMOUS_INGESTION`, Agent5 `CODE_AUDIT_TELEMETRY`, and Agent7 `DEVSECOPS_ARCHITECT`.

## Context

OPF delivery evidence crosses Jira, Confluence, Slack, Git, CI/CD, Temporal, Kafka, gateway, microservices, ACL adapters, and runtime telemetry. Auditability fails if each tool keeps its own unlinked correlation model.

## Decision

Use W3C `traceparent` and `tracestate` as the common evidence spine, with `epochSeconds`, `epochMillis`, and `occurredAt` stored on every traceability record. Each agentive workflow step must create or propagate trace context and store references to Jira keys, Confluence page IDs, Slack thread URLs, CI run IDs, Git commit IDs, deployment IDs, and memory write IDs.

## Consequences

- Audit evidence can be reconstructed across tool and runtime boundaries.
- Async steps must persist trace context into event envelopes.
- Cross-tool ordering no longer depends on localized display time because every traceability record carries epoch seconds and milliseconds.
- Trace metadata must exclude PII, secrets, account data, and regulated sensitive payloads.
- Memory writes must include provenance, trust score, sanitization status, and approval state.

## Evidence

- Design: [OPF W3C Traceability](../w3c_traceability_v4.md)
- Diagram: [Agentive W3C Traceability](../diagrams/rendered/Agentive_W3C_Traceability_v4.svg)
- Tests: `SdlcArchitectureWorkflowImplTest` verifies traceability as a required SDLC output.
