# TODO Checklist — OPF_Agentive_Platform_V4

**Backlog:** [BACKLOG.md](BACKLOG.md) | **Epics & Evidence Log:** [docs/gap_todo_v4.md](docs/gap_todo_v4.md) | **Quality Review:** [docs/architecture_quality_review_v4.md](docs/architecture_quality_review_v4.md)

## Baseline Hygiene & Toolchain (`Done` for ADM Review)
- [x] Append comprehensive compile/runtime artifact guardrails to `.gitignore` and add `opf-nebras-mcp-server/.gitignore`.
- [x] Validate all 6 Java modules (`mvn verify`) on Java 26 JVM runtime (`21` bytecode target for Spring Boot 3.2.x ASM compatibility) with ByteBuddy `1.17.5` and JaCoCo `0.8.15` (86% gate active on `cognitive-layer`, `anti-corruption-layer`, `opf-nebras-java-sdk`).
- [x] Create TOGAF 10 ADM Cycle review (`docs/togaf_adm_cycle_review_v4.md`), [`BACKLOG.md`](BACKLOG.md), [`TODO.md`](TODO.md), and `docs/diagrams/togaf_adm_cycle_v4.puml` (SVG + PNG).

## Wave 1 — P0 Regulated Production Blockers (`#1`–`#3`)
- [ ] Add server-side DPoP proof validation, mTLS enforcement at Kong/mesh, and CAAP/FAPI2 CI tests (`#1`).
- [ ] Extend TPP, LFI, customer, operator, and Agent-FTE identity separation across services, including verified principal resolution in `FetchAccountsService` (`#1`).
- [ ] Replace regex-only sanitization with structured JSON field classification + irreversible token mapping + regression corpus (`#2`).
- [ ] Extend `ProbabilisticToDeterministicSandwich` into MCP tool execution, schema validation, and memory-write admission (`#2`).
- [ ] Replace `InMemoryConsentRepository` with MongoDB persistence + indexes, add Keycloak integration tests, and run OpenAPI checks in CI (`#3`).

## Wave 2 — P1 Platform Resilience, Economics, ACL & Observability (`#4`–`#11`)
- [ ] Split Kong routes, enforce TPP quotas/replay protection, and standardize developer portal + error envelopes (`#4`).
- [ ] Implement `mediator-layer` transactional outbox, Kafka retry/DLQ/idempotency, and Temporal compensation paths (`#5`).
- [ ] Add PDB/HPA/NetworkPolicies, DR/BCP runbooks, and JVM sizing/thread/GC guidance per microservice HLD/LLD (`#6`, `#10`).
- [ ] Add OpenTelemetry tracing, model-route SLOs, runtime log redaction tests, and CAB/ARB evidence pack automation (`#7`).
- [ ] Replace `InMemorySemanticCacheStore` with `pgvector`, make token budget decrements atomic, capture real model tokens, and test MCP contracts (`#8`).
- [ ] Extend DDD/hexagonal BaaS ACL slices from account-query to loan, payment, entitlement, and risk APIs (`#9`).
- [ ] Connect Jira HITL ledger, Slack notifications, and Confluence evidence publication adapters (`#11`).

## Wave 3 — P2 Quality Scale-Out & Native Java 26 Bytecode (`#12`)
- [ ] Extend 86% JaCoCo coverage gate to `ai-patterns`, `identity-access`, and `mediator-layer`, and add threat models (`#12`).
- [ ] Upgrade Spring Boot `3.2.x` -> `4.1.x` (Spring Framework 7) for native `--release 26` classfiles (`OPF4-US-014`).
