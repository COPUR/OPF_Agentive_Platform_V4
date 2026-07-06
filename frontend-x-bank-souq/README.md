# X-Bank Souq Developer Portal

This React/Vite application is the current implemented developer portal surface for OPF_Agentive_Platform_V4. It presents the TPP onboarding, API catalogue, dashboard, and Open Finance readiness views used by partner and internal platform stakeholders.

## Role In The Platform

- Displays API catalogue and onboarding states for TPP-facing journeys.
- Aligns with the backend API families documented in `docs/api/opf-agentive-platform-v4-api-contract-v0.1.0-openapi-3.1.yaml`.
- Represents the implemented portal surface, while `presentation-layer/*` contains separate Next.js shells for future portal and HITL experiences.

## Local Commands

```bash
npm install
npm run dev
npm run build
npm run lint
```

## Architecture Notes

- Runtime: React 19, TypeScript, Vite.
- Route ownership: the portal should call Kong/API gateway routes once production ingress is hardened.
- Current focus: dashboard, API catalogue, TPP onboarding, and operating model visibility.
- Open gaps remain in `docs/gap_todo_v4.md` for gateway policies, quotas, audit logging, and production route ownership.
