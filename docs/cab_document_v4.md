# Change Advisory Board (CAB) Document
**Project:** OPF_Agentive_Platform_V4

## 1. Change Summary
Deployment of the v4 Open Finance API Gateway and Mediator layer.

## 2. Deployment Risks
- **Risk 1:** Heavy initial load on BaaS provider APIs during cache warming or silver-copy replay.
- **Mitigation:** Rate limiters applied at the Kong API/AI Gateway layer, with service-level back-pressure still tracked as a hardening item.
- **Risk 2:** Network partition between the Mediator and Kafka Outbox.
- **Mitigation:** Fallback to local Postgres transactional persistence until Kafka heals.
- **Risk 3:** WebSocket connection drops during long-running Agentive chat sessions.
- **Mitigation:** React/Vite and Next.js portal surfaces must reconnect and fetch missed `SessionMemory` state upon reconnection; route ownership is documented in the C4 container diagram.
- **Risk 4:** Runaway LLM execution costs.
- **Mitigation:** `FteCostOptimizer` actively enforces Agent-FTE budgets and throws `InsufficientFteBudgetException` if limits are exceeded. Production release also requires real token telemetry, atomic budget updates, model-route metrics, and Jira HITL escalation for budget exceptions.
- **Risk 5:** Gateway and service-level authorization drift.
- **Mitigation:** identity-access now enforces issuer, audience, scope, identity type, expiry, and client binding in Spring Security tests. Kong policy parity and DPoP proof validation remain release blockers tracked in the backlog.
- **Risk 6:** Agent-generated architecture or deployment outputs bypass human approval.
- **Mitigation:** `SdlcArchitectureWorkflow` routes collaboration through Slack but requires Jira HITL approval by the Front Deployed Engineer, ARB, CAB, risk, compliance, and product owners before production promotion. `.github/workflows/opf-devsecops-v4.yml` collects tests, scans, diagram renders, documentation checks, and evidence manifests before the deployment gate.
- **Risk 7:** AI-native bibles, HLD/LLD, integration diagrams, and release evidence drift apart.
- **Mitigation:** CAB evidence must include the AI-native bible review note, rendered PlantUML SVG/PNG outputs, markdown link checks, ADR references, and a confirmation that `docs/ai-native-pillars.md` and `docs/ai-native.md` remain accurate or were updated.
- **Risk 8:** Load-demand Agent-FTE activation amplifies token spend, CI/CD queues, or release pressure during incidents.
- **Mitigation:** Agent5/Agent7/Agent9 load-demand work must remain budgeted, trace-linked, and HITL-gated for regulated changes. Load-demand does not grant deployment authority.
- **Risk 9:** Probabilistic model output is mistaken for a deterministic approval or executable payload.
- **Mitigation:** `ModelAgnosticHarness` applies the sandwich analyzer before response persistence. CAB evidence must show accepted, degraded-to-rule, or HITL-required status for AI-generated side-effect candidates.

## 3. Rollback Plan
- Utilizing GitOps (ArgoCD), any failure triggers an immediate automated revert to the previous verified Helm chart state.
- No direct database migrations (schema changes) will be executed in this phase to allow instant pod rollbacks without data corruption.
- Deployment evidence must include the W3C trace ID, epoch seconds, epoch milliseconds, CI run ID, Jira approval key, Confluence page IDs, release tag, smoke-test result, SLO snapshot, and rollback target.
- Agent Economy evidence must include estimated and actual tokens, model route, guardrail cost, cache decision, Agent-FTE role, budget exception status, quality/rework outcome, and approval decision.
- Diagram evidence must include refreshed SVG and PNG renders for changed PlantUML sources, including AI-native bible governance, data lifecycle, agent timing, ADM/SDLC, integration, and ACL diagrams when affected.
- Java source changes must include local test evidence. Coverage-gated modules must keep JaCoCo instruction coverage at or above 86%; current gated slices are cognitive, ACL, and SDK.
- Sandwich evidence must include model route, confidence signal, schema/policy result, side-effect class, deterministic exit status, and HITL approval key when required.
