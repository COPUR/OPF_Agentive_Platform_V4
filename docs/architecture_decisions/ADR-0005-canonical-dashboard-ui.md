# ADR-0005: Canonical Open Finance Customer Dashboard UI (OPF-19 & OPF-36)

- **Status:** Accepted (7 Dec 2026, OPF MVP-4 / OPF-47)
- **Deciders:** OPF Business, Data, Application, and Security Architects

## Decision
1. `frontend-x-bank-souq` (React 19 + Vite static SPA served via pinned Nginx under Twelve-Factor runtime `config.js`) is the canonical customer and operator Open Finance Dashboard UI (`OPF-36`, journey `OF-J4-DASH-UI`).
2. `presentation-layer/internal-hitl-dashboard` remains the internal Agent-FTE HITL console, and `presentation-layer/developer-portal` remains the developer portal shell.
3. All browser runtime endpoints (`OPF_API_BASE_URL`, `OPF_OIDC_ISSUER_URL`, `OPF_OIDC_CLIENT_ID`, `NEXT_PUBLIC_AGENT_WS_URL`) must come from environment configuration, with zero hardcoded `localhost` hosts or secrets in compiled UI bundles.
4. Customer browser authentication uses OIDC Authorization Code + PKCE (`S256`) against `:18401` with access tokens held exclusively in JS memory (never `localStorage` or `sessionStorage`).
