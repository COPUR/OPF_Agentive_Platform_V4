# OPF Developer Portal Shell

This Next.js application is a presentation-layer shell for the future OPF developer portal. It is separate from the currently implemented React/Vite portal in `frontend-x-bank-souq`.

## Role In The Platform

- Provides a Next.js target shell for richer developer portal journeys (`frontend-x-bank-souq` is the canonical implemented Open Finance UI per [ADR-0005](../../docs/architecture_decisions/ADR-0005-canonical-dashboard-ui.md)).
- Configure `NEXT_PUBLIC_AGENT_WS_URL` via environment variables (see `.env.example`); zero hardcoded hostnames in source.
- Should consume the same versioned OpenAPI contract and gateway route model as `frontend-x-bank-souq`.
- Must not become a second source of truth for onboarding state, API catalogue metadata, or HITL approvals.

## Local Commands

```bash
npm install
npm run dev
npm run build
npm run lint
```

## Architecture Notes

- Runtime: Next.js 16, React 19, TypeScript.
- Production ingress should route through Kong/API gateway after route ownership and security policies are finalized.
- Current status: shell-level presentation app, not the canonical implemented portal.
- Related docs: `docs/system_architecture_v4.md`, `docs/technology_architecture_v4.md`, and `docs/deployment_plan_v4.md`.
