# OPF W3C Traceability V4

This document defines end-to-end traceability for OPF agentive delivery and runtime flows. The objective is one evidence chain from Jira PRD/BRD intake through architecture, code, test, CI/CD, deployment, Slack collaboration, Confluence publication, and production telemetry.

![Agentive W3C Traceability](diagrams/rendered/Agentive_W3C_Traceability_v4.svg)

## Trace Context

All workflow events, agent messages, tool calls, Jira approvals, Confluence pages, Git commits, CI runs, and deployment events must carry or reference a W3C trace context plus epoch time fields:

| Field | Usage |
|---|---|
| `traceparent` | Primary W3C trace context. Stored in workflow state, evidence records, Slack summaries, Jira tasks, Confluence page metadata, and CI artifact names. |
| `tracestate` | Vendor and domain-specific routing metadata, excluding secrets and regulated personal data. |
| `baggage` | Minimal non-sensitive context such as `opf.domain`, `jira.key`, `agent.role`, `approval.gate`, and `service.name`. |
| `epochSeconds` | Unix epoch seconds for ordering cross-tool records without timezone ambiguity. |
| `epochMillis` | Unix epoch milliseconds for CI, runtime, event, and memory evidence ordering. |
| `occurredAt` | UTC ISO-8601 timestamp derived from the epoch value for human review. |
| `x-correlation-id` | API and event correlation fallback where W3C headers cannot be propagated. |
| `x-interaction-id` | Open Finance customer/TPP interaction correlation. |
| `x-consent-id` | Consent-bound resource access correlation where applicable. |
| `x-evidence-id` | Immutable evidence artifact identifier for audit packs. |

## Span Taxonomy

| Span Name | Owner | Evidence |
|---|---|---|
| `jira.prd.ingest` | Agent1 | Parsed PRD/BRD, source keys, acceptance criteria. |
| `agent.traceability.register` | Agent1 | Trace register, epoch fields, evidence IDs, propagation map. |
| `business.capability.map` | Agent10 | Business epics, OPF domain capabilities, journeys. |
| `architecture.topology.synthesize` | Agent2 | C4 views, CMDB dependencies, contract inventory. |
| `opf.microservice.design` | Agent6 | HLD/LLD, ports/adapters, API, ACL, mediator and JVM guidance. |
| `data.lifecycle.design` | Agent8 | Data contracts, silver copies, retention, lineage, classification. |
| `sre.operational.review` | Agent9 | SLOs, DORA, capacity, reliability actions, runbooks. |
| `devsecops.pipeline.design` | Agent7 | CI/CD gates, scans, SBOM, promotion, rollback. |
| `compliance.validation` | Agent3 | CBUAE/FAPI/PCI/privacy/AI safety controls and exceptions. |
| `adr.generate` | Agent2 | ADR context, decision, consequences, tests, links. |
| `tdd.hexagonal.plan` | Agent6 | Domain, application, adapter, contract, security, observability tests. |
| `slack.collaboration.publish` | Agent4 | Slack thread summary and links. |
| `jira.hitl.approval` | Agent4 and Front Deployed Engineer | Approval task, decision, approver, time, constraints. |
| `confluence.documentation.publish` | Agent4 | Published page IDs and documentation manifest. |
| `deployment.memory.skill.update` | Agent5 | Sanitized memory write, telemetry, skill proposal, HITL status. |
| `ai.sandwich.exit` | Harness / Agent3 | Deterministic status, confidence signal, schema/policy result, side-effect class, fallback/HITL evidence. |

## Evidence Chain

The minimum audit trail for any OPF delivery item is:

1. Jira requirement key and PRD/BRD version.
2. W3C trace ID plus `epochSeconds`, `epochMillis`, and `occurredAt`.
3. Business capability and OPF domain classification.
4. HLD/LLD and diagram references.
5. ADR references.
6. TDD test references and CI run ID.
7. Security, contract, architecture, documentation, and deployment gate results.
8. Slack thread URL.
9. Jira HITL approval key and decision.
10. Confluence page IDs.
11. Deployment ID, release tag, SLO snapshot, and rollback state.
12. Memory write ID and skill-evolution approval status.
13. Sandwich exit status for AI-generated outputs that affect code, documentation, memory, deployment, provider calls, or approvals.

## Security Rules

- Do not place PII, secrets, account numbers, EIDs, PANs, tokens, private keys, or sensitive payload fragments in `tracestate`, `baggage`, Slack messages, Jira titles, Confluence titles, logs, or evidence artifact names.
- Epoch fields are allowed in logs, Slack, Jira, Confluence, CI artifacts, and evidence stores because they carry timing only. They must be generated from trusted platform clocks and stored as immutable evidence metadata.
- Store sensitive detail in governed evidence stores only, with classification, retention, and access policy.
- Memory writes must store provenance, trust score, sanitization status, source, trace ID, and approval state.
- Retrieved memory must be revalidated before being injected into an agent prompt or tool-call context.
- A failed policy decision must write a traceable denial event and stop external side effects.
- A degraded or HITL-required sandwich decision must preserve model route, confidence signal, schema/policy result, side-effect class, trace ID, and epoch fields before stopping or rerouting the action.

## Runtime Propagation

Open Finance request handlers, agent workflow activities, Slack/Jira/Confluence adapters, CI jobs, Kafka events, and deployment controllers must propagate the same trace ID whenever they are part of the same delivery item. For async boundaries, persist the trace context and epoch fields into the event envelope and recreate the child span on consumption.
