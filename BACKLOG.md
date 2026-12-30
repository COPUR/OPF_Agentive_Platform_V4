# Product Backlog — OPF_Agentive_Platform_V4 (TOGAF 10 ADM & Wave Roadmap)

**ADM Review:** [docs/togaf_adm_cycle_review_v4.md](docs/togaf_adm_cycle_review_v4.md)  
**Detailed Epics & Evidence Log:** [docs/gap_todo_v4.md](docs/gap_todo_v4.md) | **Checklist:** [TODO.md](TODO.md)

---

## TOGAF ADM Phase Mapping to V4 Delivery Epics

| Epic / Issue Ref | TOGAF ADM Phase | BDAT Domain | Priority | Wave | Status | Lead Agent-FTEs |
| :--- | :--- | :--- | :--- | :--- | :--- | :--- |
| `OPF4-EPIC-00` (Toolchain & Guardrails) | Preliminary Phase | Tech / Governance | P0 | Baseline | `DONE` | Agent7, Agent6 |
| [#1 FAPI 2.0, DPoP, mTLS & Identity Separation](docs/gap_todo_v4.md#github-delivery-governance) | Phase C (App) / Phase D | Security / Tech | P0 | Wave 1 | `DONE` | Agent3, Agent7, Agent6 |
| [#2 AI Data Protection & Side-Effect Admission](docs/gap_todo_v4.md#github-delivery-governance) | Phase C (Data & App) | Data / Security | P0 | Wave 1 | `IN_PROGRESS` | Agent3, Agent8, Agent6, Agent5 |
| [#3 Consent, TPP Admission & OpenAPI Gates](docs/gap_todo_v4.md#github-delivery-governance) | Phase B / Phase C | Business / Data | P0 | Wave 1 | `IN_PROGRESS` | Agent6, Agent8, Agent3, Agent7 |
| [#4 Kong API Platform & Developer Onboarding](docs/gap_todo_v4.md#github-delivery-governance) | Phase D / Phase C | Technology / App | P1 | Wave 2 | `READY` | Agent6, Agent7, Agent10 |
| [#5 Mediator Outbox, Idempotency & Saga](docs/gap_todo_v4.md#github-delivery-governance) | Phase C / Phase E | Data / App | P1 | Wave 2 | `IN_PROGRESS` | Agent6, Agent9, Agent7, Agent8 |
| [#6 Runtime Resilience, DR/BCP & Containment](docs/gap_todo_v4.md#github-delivery-governance) | Phase D / Phase F | Technology / Ops | P1 | Wave 2 | `READY` | Agent9, Agent7, Agent5 |
| [#7 End-to-End Observability, SLOs & Evidence](docs/gap_todo_v4.md#github-delivery-governance) | Phase G / Phase H | Operations / Gov | P1 | Wave 2 | `IN_PROGRESS` | Agent5, Agent9, Agent7, Agent1 |
| [#8 Model-Agnostic MCP, `pgvector` Cache & FinOps](docs/gap_todo_v4.md#github-delivery-governance) | Phase C / Phase H | AI / Data / Econ | P1 | Wave 2 | `IN_PROGRESS` | Agent5, Agent7, Agent6, Agent8 |
| [#9 OPF Domain APIs & Typed BaaS ACL Slices](docs/gap_todo_v4.md#github-delivery-governance) | Phase B / Phase C | Business / App | P1 | Wave 2 | `IN_PROGRESS` | Agent6, Agent8, Agent10 |
| [#10 JVM, 12-Factor & Capacity Controls](docs/gap_todo_v4.md#github-delivery-governance) | Phase D / Phase F | Technology / SRE | P1 | Wave 2 | `IN_PROGRESS` | Agent9, Agent6, Agent7, Agent5 |
| [#11 Jira HITL, Slack & Confluence Adapters](docs/gap_todo_v4.md#github-delivery-governance) | Phase B / Phase G | Governance / Comms | P1 | Wave 2 | `READY` | Agent4, Agent1, Agent5, Agent7 |
| [#12 TDD, Threat Models, Coverage & Boot 4.1.x](docs/gap_todo_v4.md#github-delivery-governance) | Preliminary / Phase G–H | Quality / Gov | P2 | Wave 3 | `IN_PROGRESS` | Agent6, Agent7, Agent3, Agent5 |

---

## Highlighted Backlog Stories & Acceptance Criteria

### Wave 1 — Regulated Production Boundary (P0 Blockers)
- **`OPF4-US-001`** *(Epic #1 | `DONE`)*: Stateless Spring Security OAuth2 resource-server gates (`ApiSecurityConfig`, `JwtClaimAuthorizationManager`).
- **`OPF4-US-002`** *(Epic #1 | `DONE`)*: Server-side DPoP proof validation (`DpopProofValidator`, RFC 9449), RFC 8705 mTLS certificate-bound token verification (`MtlsCertificateBindingValidator`), Kong `mtls-auth` and Istio `PeerAuthentication: STRICT` / `DestinationRule: ISTIO_MUTUAL` / `AuthorizationPolicy` manifests, and CAAP/FAPI 2.0 executable CI compliance tests (`CaapFapi2ExecutableComplianceCiTest`).
- **`OPF4-US-003`** *(Epic #1 | `DONE`)*: Replaced placeholder principal resolution in `FetchAccountsService` with hexagonal `PrincipalResolverPort` + `JwtPrincipalResolverAdapter` (`sub`/`client_id` JWT extraction with deterministic opaque fallback and anonymous handling), and extended five-family (`TPP`, `LFI`, `CUSTOMER`, `INTERNAL_OPERATOR`, `AGENT_FTE`) identity separation across Kong, Istio, `party-data-service`, `cognitive-layer`, `anti-corruption-layer`, `ai-patterns` (including HITL separation of duties), and `mediator-layer` (`OPF-7` / `OPF4-T02`).
- **`OPF4-US-004`** *(Epic #2 | `IN_PROGRESS`)*: Added `StructuredOpenFinanceSanitizer`, `PiiTokenVault` (deterministic tokenization + gated downstream reconstruction), and `AiSecurityRegressionCorpusTest`; remaining: extend `ProbabilisticToDeterministicSandwich` into MCP tool execution and OpenAPI/MCP JSON schema validation.
- **`OPF4-US-005`** *(Epic #3 | `IN_PROGRESS`)*: Replaced untyped Mongo repository with typed `PartyProfileDocument`, `ConsentDocument`, `TppApplicationDocument` (`@Document`/`@Indexed`), `MongoConsentRepositoryAdapter`, and `MongoTppApplicationRepositoryAdapter` (`opf.persistence.mode=mongodb`); remaining: live Keycloak Admin API integration test and CI OpenAPI contract validation.

### Wave 2 — Platform Hardening, BaaS ACL & Agent Economics (P1)
- **`OPF4-US-006`** *(Epic #4 | `READY`)*: Split Kong routes, add TPP quotas/replay protection/audit logs, and align portal onboarding states.
- **`OPF4-US-007`** *(Epic #5 | `IN_PROGRESS`)*: Implemented hexagonal `mediator-layer` transactional outbox (`PaymentCommand`, `OutboxEvent`, `PaymentCommandService`, idempotency deduplication, retry/DLQ transitions, `MediatorOutboxTest`) and activated 86% JaCoCo `0.8.15` gate; remaining: live Kafka broker consumer retry/DLQ wiring and Temporal compensation paths.
- **`OPF4-US-008`** *(Epic #6, #10 | `READY`)*: Document and enforce JVM sizing (`-XX:MaxRAMPercentage`, G1GC, bounded worker pools), PDB/HPA/NetworkPolicies, and DR/BCP runbooks.
- **`OPF4-US-009`** *(Epic #7 | `IN_PROGRESS`)*: Wire OpenTelemetry tracing across all 5 service boundaries, define model-route SLOs, and export trace/epoch-linked CAB/ARB evidence packs.
- **`OPF4-US-010`** *(Epic #8 | `IN_PROGRESS`)*: Made `FteCostOptimizer` budget decrement concurrency-safe with per-role `ReentrantLock` (`FteCostOptimizerConcurrencyTest`) and added stateless `PromptOptimizationPolicy` with deterministic fallback templates; remaining: `pgvector` cache adapter, real model token capture, and MCP contract tests.
- **`OPF4-US-011`** *(Epic #9 | `IN_PROGRESS`)*: Expanded typed DDD BaaS ACL pattern to provider payment submission (`SubmitProviderPaymentUseCase`, `ProviderPaymentService`, `BaaSProviderPaymentAdapter`, `ProviderPaymentAclController`, idempotency & trace/epoch audit evidence); remaining: loan, entitlement, and risk slices.
- **`OPF4-US-012`** *(Epic #11 | `READY`)*: Wire production Jira HITL approval, Slack coordination, and Confluence evidence publication adapters.

### Wave 3 — Toolchain Evolution & Quality Scale-Out (P1 — Prioritized with Wave 2)
- **`OPF4-US-013`** *(Baseline | `DONE`)*: Configure all 6 modules on Java 26 JVM runtime (`21` bytecode target) with ByteBuddy `1.17.5`, JaCoCo `0.8.15`, `.gitignore` build-artifact guardrails, and TOGAF ADM diagram/review pack.
- **`OPF4-US-014`** *(Epic #12 | `DONE` — Accepted via [ADR-0015](docs/adr/ADR-0015-spring-boot-4-1-modernization-and-wave2.md))*: Enforced 86% JaCoCo `0.8.16` gate across modules (`>=90%` security packages), formal STRIDE threat models, and completed **Spring Boot `3.2.3 -> 4.1.3` + Java 25 LTS (`--release 25`, modular starters, Jackson 3 `tools.jackson`, Hibernate 7 JPA, Spring Kafka 4 `@RetryableTopic`, `@Validated @ConfigurationProperties`, SHA-pinned CI & `maven-enforcer-plugin`)** per [ADR-0015](docs/adr/ADR-0015-spring-boot-4-1-modernization-and-wave2.md).
