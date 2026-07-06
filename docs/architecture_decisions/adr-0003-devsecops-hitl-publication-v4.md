# ADR-0003: DevSecOps, HITL Approval, And Documentation Publication Gates

## Status

Accepted

## Date

2026-07-05

## Owner

Agent4 `STAKEHOLDER_SIGNOFF`, Agent7 `DEVSECOPS_ARCHITECT`, and the Front Deployed Engineer.

## Context

Regulated OPF delivery cannot rely on informal chat approval or code-only CI. It needs explicit tests, scans, evidence generation, documentation publication, and human approval before deployment.

## Decision

Add an OPF DevSecOps V4 workflow that runs Java tests, frontend builds, OpenAPI smoke validation, hexagonal boundary checks, PlantUML rendering, markdown link validation, secret/dependency/IaC/container scans, and evidence generation.

Slack remains informational. Jira is the approval ledger. Confluence is the published documentation target. Environment promotion requires HITL approval by the Front Deployed Engineer and relevant ARB/CAB/risk/compliance approvers.

## Consequences

- Production promotion is blocked by failing tests, scans, documentation, traceability, or approval evidence.
- CI/CD artifacts become reusable CAB/ARB audit evidence.
- Documentation must be updated with behavior, architecture, risk, or delivery-process changes.
- Slack summaries must link to Jira approvals rather than replace them.

## Evidence

- CI/CD: `.github/workflows/opf-devsecops-v4.yml`
- Design: [OPF Agentive SDLC Workflow](../agentive_sdlc_workflow_v4.md)
- Diagram: [Agentive DevSecOps Pipeline](../diagrams/rendered/Agentive_DevSecOps_Pipeline_v4.svg)
