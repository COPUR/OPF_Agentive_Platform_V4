# ADR-0001: Agentive OPF SDLC Workflow V4

## Status

Accepted

## Date

2026-07-05

## Owner

Agent2 `TOPOLOGY_SYNTHESIS`, Agent4 `STAKEHOLDER_SIGNOFF`, and the Front Deployed Engineer.

## Context

Business units provide OPF PRD/BRD inputs through Jira, with supporting Confluence context, CMDB topology, Nebras reports, and HITL estimates. The platform needs one governed flow that creates architecture decisions, HLD/LLD, TDD implementation plans, DevSecOps gates, W3C traceability, Slack collaboration, Jira approvals, Confluence publication, and deployment-time agent memory updates.

## Decision

Use `SdlcArchitectureWorkflow` as the durable Temporal workflow for PRD/BRD-to-production delivery. The workflow executes 15 activities across Agent1-Agent10 and preserves external side effects behind activity boundaries.

The workflow must produce:

- Sanitized intake and traceability register with W3C trace context plus epoch seconds/milliseconds.
- Business architecture.
- Topology and C4 design.
- OPF microservice HLD/LLD with hexagonal DDD and 12-factor guidance.
- Data lifecycle design.
- SRE and DORA design.
- DevSecOps design and CI/CD gates.
- Compliance validation.
- ADRs and TDD backlog.
- Slack collaboration plan.
- Jira HITL approval plan.
- Confluence publication manifest.
- Deployment memory and skill-evolution proposal.

## Consequences

- The SDLC flow becomes durable, replayable, and auditable.
- Agents can collaborate, but sensitive changes remain blocked by Jira HITL approval.
- Documentation and evidence become first-class workflow outputs.
- External Slack/Jira/Confluence writes must remain adapters, not domain logic.

## Evidence

- Tests: `mvn -q -f ai-patterns/pom.xml -Dtest=SdlcArchitectureWorkflowImplTest,SdlcArchitectureActivitiesImplTest test`
- Design: [OPF Agentive SDLC Workflow](../agentive_sdlc_workflow_v4.md)
- Traceability: [OPF W3C Traceability](../w3c_traceability_v4.md)
- Diagram: [Agentive SDLC Workflow](../diagrams/rendered/Agentive_SDLC_Workflow_v4.svg)
