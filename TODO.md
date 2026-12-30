# TODO Checklist — OPF_Agentive_Platform_V4

**Backlog:** [BACKLOG.md](BACKLOG.md) | **Epics & Evidence Log:** [docs/gap_todo_v4.md](docs/gap_todo_v4.md) | **Quality Review:** [docs/architecture_quality_review_v4.md](docs/architecture_quality_review_v4.md)

## Baseline Hygiene & Toolchain (`Done` for ADM Review)
- [x] Append comprehensive compile/runtime artifact guardrails to `.gitignore` and add `opf-nebras-mcp-server/.gitignore`.
- [x] Validate all 6 Java modules (`mvn verify`) on Java 25 LTS JVM runtime emitting native `--release 25` classfiles (major `69`) under Spring Boot `4.1.3` (Spring Framework `7.0.11`, Spring Kafka `4.1.3`, Jackson `3.1.8`) with ByteBuddy `1.18.17` and JaCoCo `0.8.16` (86% gate active across modules; `opf-nebras-java-sdk` JUnit `6.0.3`).
- [x] Create TOGAF 10 ADM Cycle review (`docs/togaf_adm_cycle_review_v4.md`), [`BACKLOG.md`](BACKLOG.md), [`TODO.md`](TODO.md), and `docs/diagrams/togaf_adm_cycle_v4.puml` (SVG + PNG).

## Wave 1 — P0 Regulated Production Blockers (`#1`–`#3`)
- [x] Add server-side DPoP proof validation (`DpopProofValidator` + `DpopProofValidatorTest` in `identity-access/party-data-service`) (`#1`).
- [x] Add mTLS enforcement at Kong/mesh and CAAP/FAPI2 executable CI tests (`#1`).
- [x] Replace placeholder principal resolution in `FetchAccountsService` with hexagonal `PrincipalResolverPort` + `JwtPrincipalResolverAdapter` (`#1`).
- [x] Extend TPP, LFI, customer, operator, and Agent-FTE identity separation across remaining gateways and services (`#1`).
- [x] Replace regex-only sanitization with structured JSON field classification (`StructuredOpenFinanceSanitizer`) + irreversible token mapping (`PiiTokenVault`) + security regression corpus (`AiSecurityRegressionCorpusTest`) (`#2`).
- [ ] Extend `ProbabilisticToDeterministicSandwich` into MCP tool execution, schema validation, and memory-write admission (`#2`).
- [x] Add typed MongoDB documents & indexes (`PartyProfileDocument`, `ConsentDocument`, `TppApplicationDocument`) and conditional MongoDB adapters for consent and TPP repositories (`#3`).
- [ ] Add Keycloak Admin API integration tests and run automated OpenAPI validation in CI (`#3`).

## Wave 2 — P1 Platform Resilience, Economics, ACL & Observability (`#4`–`#11`)
- [ ] Split Kong routes, enforce TPP quotas/replay protection, and standardize developer portal + error envelopes (`#4`).
- [x] Implement hexagonal `mediator-layer` transactional outbox, idempotency deduplication, retry/DLQ transitions, and 86% JaCoCo `0.8.15` gate (`#5`).
- [ ] Wire live Kafka consumer retry/DLQ broker config and Temporal compensation paths (`#5`).
- [ ] Add PDB/HPA/NetworkPolicies, DR/BCP runbooks, and JVM sizing/thread/GC guidance per microservice HLD/LLD (`#6`, `#10`).
- [ ] Add OpenTelemetry tracing, model-route SLOs, runtime log redaction tests, and CAB/ARB evidence pack automation (`#7`).
- [x] Make `FteCostOptimizer` budget decrements concurrency-safe (`ReentrantLock` per role) and add stateless `PromptOptimizationPolicy` with deterministic fallback templates (`#8`).
- [ ] Replace `InMemorySemanticCacheStore` with `pgvector`, capture real model tokens, and test MCP contracts (`#8`).
- [x] Implement second typed DDD/hexagonal BaaS ACL slice for provider payment submission (`ProviderPaymentAclController`, `ProviderPaymentService`, `BaaSProviderPaymentAdapter`) (`#9`).
- [ ] Extend DDD/hexagonal BaaS ACL slices to loan, entitlement, and risk APIs (`#9`).
- [ ] Connect Jira HITL ledger, Slack notifications, and Confluence evidence publication adapters (`#11`).

## Wave 3 — P2 Quality Scale-Out & Native Java 25 LTS Bytecode (`#12`)
- [x] Extend 86% JaCoCo coverage gate to `ai-patterns` and `identity-access` (`mediator-layer` gated at 98.45%), and add formal threat models (`#12` / `OPF-17`).
- [x] Upgrade Spring Boot `3.2.x` -> `4.1.3` (Spring Framework `7.0.11`), align native `--release 25` LTS bytecode, harden CI/Enforcer, and close out epic (`OPF4-US-014` / `OPF-18`..`OPF-18.14`, [Spring Boot 4 Rollback Runbook](docs/runbooks/spring-boot-4-rollback-runbook-v4.md); `OPF-59` waits upstream for Boot `4.2.1`; `OPF-61` deferred).
