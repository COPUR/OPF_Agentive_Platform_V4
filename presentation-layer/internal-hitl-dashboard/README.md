# OPF Internal HITL Dashboard Shell

This Next.js application is the internal Human-in-the-Loop dashboard shell for OPF_Agentive_Platform_V4. It is intended for Front Deployed Engineer, ARB, CAB, risk, compliance, and platform approval workflows.

## Role In The Platform

- Surfaces agent workflow status, blockers, evidence, and approval requests alongside the canonical customer portal `frontend-x-bank-souq` per [ADR-0005](../../docs/architecture_decisions/ADR-0005-canonical-dashboard-ui.md).
- Configure `NEXT_PUBLIC_AGENT_WS_URL` via environment variables (see `.env.example`); zero hardcoded hostnames in source.
- Aligns to the Agent-FTE operating model in `docs/agent_fte_workforce_v4.md` and the RACI matrix in `docs/agent_fte_raci_matrix_v4.md`.
- Jira remains the approval ledger; this shell must display or route approval work, not replace Jira approval evidence.

## Local Commands

```bash
npm install
npm run dev
npm run build
npm run lint
```

## Architecture Notes

- Runtime: Next.js 16, React 19, TypeScript.
- Target integration: Agent-FTE workflow status, Jira approval links, Confluence publication status, W3C traceability, and CI/CD evidence.
- Production use requires gateway route ownership, identity/RBAC binding, and audit logging.
- Related docs: `docs/agentive_sdlc_workflow_v4.md`, `docs/w3c_traceability_v4.md`, and `docs/cab_document_v4.md`.
