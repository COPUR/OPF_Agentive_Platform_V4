# Change Advisory Board (CAB) Document
**Project:** OPF-Agentive-Platform-V3

## 1. Change Summary
Deployment of the v3 Open Finance API Gateway and Mediator layer.

## 2. Deployment Risks
- **Risk 1:** Heavy initial load on legacy Finacle APIs during cache warming.
- **Mitigation:** Rate limiters applied at the Kong API/AI Gateway layer, with service-level back-pressure still tracked as a hardening item.
- **Risk 2:** Network partition between the Mediator and Kafka Outbox.
- **Mitigation:** Fallback to local Postgres transactional persistence until Kafka heals.
- **Risk 3:** WebSocket connection drops during long-running Agentive chat sessions.
- **Mitigation:** React/Vite and Next.js portal surfaces must reconnect and fetch missed `SessionMemory` state upon reconnection; route ownership is documented in the C4 container diagram.
- **Risk 4:** Runaway LLM execution costs.
- **Mitigation:** `FteCostOptimizer` actively tracks tokens and throws `InsufficientFteBudgetException` if limits are exceeded, routing the alert to the HITL dashboard instead of continuing execution.
- **Risk 5:** Gateway and service-level authorization drift.
- **Mitigation:** identity-access now enforces issuer, audience, scope, identity type, expiry, and client binding in Spring Security tests. Kong policy parity and DPoP proof validation remain release blockers tracked in the backlog.

## 3. Rollback Plan
- Utilizing GitOps (ArgoCD), any failure triggers an immediate automated revert to the previous verified Helm chart state.
- No direct database migrations (schema changes) will be executed in this phase to allow instant pod rollbacks without data corruption.
