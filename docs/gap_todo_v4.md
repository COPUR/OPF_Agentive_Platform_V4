# OPF_Agentive_Platform_V4 Gap To-Do List

This backlog turns the role-fit gap analysis into executable work. Items are grouped by the regulated banking capability they unblock.

## GitHub Delivery Governance

**Last portfolio review:** 2026-08-03

**Operational board:** [OPF Agentive Platform V4 Delivery](https://github.com/users/COPUR/projects/2)

**Release milestone:** [V4 Production Readiness](https://github.com/COPUR/OPF_Agentive_Platform_V4/milestone/1)

The detailed checklist in this document, alongside root [`BACKLOG.md`](../BACKLOG.md), [`TODO.md`](../TODO.md), and the [TOGAF 10 ADM Cycle Review](togaf_adm_cycle_review_v4.md), forms the governed delivery baseline. GitHub issues are delivery epics that consolidate related checklist items into testable outcomes. At the 2026-08-03 review, 37 open checklist items were grouped into 12 epics: three P0 release blockers, eight P1 production-hardening epics, and one P2 governance scale-out epic.

| Epic | Priority | Delivery Wave | Size | Responsible Agent-FTEs |
|---|---|---|---:|---|
| [#1 FAPI 2.0, DPoP, mTLS, and identity separation](https://github.com/COPUR/OPF_Agentive_Platform_V4/issues/1) | P0 | Wave 1 | XL | Agent3, Agent7, Agent6 |
| [#2 AI data protection and deterministic side-effect admission](https://github.com/COPUR/OPF_Agentive_Platform_V4/issues/2) | P0 | Wave 1 | XL | Agent3, Agent8, Agent6, Agent5 |
| [#3 Consent, TPP admission, and API contract gates](https://github.com/COPUR/OPF_Agentive_Platform_V4/issues/3) | P0 | Wave 1 | L | Agent6, Agent8, Agent3, Agent7 |
| [#4 Kong API platform and developer onboarding](https://github.com/COPUR/OPF_Agentive_Platform_V4/issues/4) | P1 | Wave 2 | L | Agent6, Agent7, Agent10 |
| [#5 Mediator outbox, idempotency, retry, and compensation](https://github.com/COPUR/OPF_Agentive_Platform_V4/issues/5) | P1 | Wave 2 | XL | Agent6, Agent9, Agent7, Agent8 |
| [#6 Runtime resilience, DR/BCP, and agent containment](https://github.com/COPUR/OPF_Agentive_Platform_V4/issues/6) | P1 | Wave 2 | XL | Agent9, Agent7, Agent5 |
| [#7 End-to-end observability, SLOs, and evidence packs](https://github.com/COPUR/OPF_Agentive_Platform_V4/issues/7) | P1 | Wave 2 | L | Agent5, Agent9, Agent7, Agent1 |
| [#8 Model-agnostic MCP, semantic cache, and Agent FinOps](https://github.com/COPUR/OPF_Agentive_Platform_V4/issues/8) | P1 | Wave 2 | XL | Agent5, Agent7, Agent6, Agent8 |
| [#9 OPF domain APIs and typed BaaS ACL integrations](https://github.com/COPUR/OPF_Agentive_Platform_V4/issues/9) | P1 | Wave 2 | XL | Agent6, Agent8, Agent10 |
| [#10 JVM, 12-factor, and container capacity controls](https://github.com/COPUR/OPF_Agentive_Platform_V4/issues/10) | P1 | Wave 2 | L | Agent9, Agent6, Agent7, Agent5 |
| [#11 Jira HITL, Slack, and Confluence adapters](https://github.com/COPUR/OPF_Agentive_Platform_V4/issues/11) | P1 | Wave 2 | L | Agent4, Agent1, Agent5, Agent7 |
| [#12 TDD, exception coverage, threat models, and quality gates](https://github.com/COPUR/OPF_Agentive_Platform_V4/issues/12) | P2 | Wave 3 | L | Agent6, Agent7, Agent3, Agent5 |

### Recommended Execution Sequence

1. Close issues #1-#3 as the regulated production boundary. No payment or autonomous side-effect path should be promoted before these controls pass.
2. Start issues #7 and #10 early in Wave 2 so every subsequent implementation produces telemetry, capacity evidence, and operable service defaults.
3. Deliver issue #4 for governed ingress, issue #5 for durable command processing, and issue #6 for recovery and containment.
4. Promote issue #8 only after AI data-protection gates from issue #2 are executable; keep cache and prompt optimization fail-open only to deterministic fallback, never to ungoverned model execution.
5. Expand business capability through issue #9 after consent, mediator, observability, and runtime prerequisites are demonstrable.
6. Implement issue #11 alongside delivery work so Jira remains the HITL approval ledger and Confluence receives only approved evidence.
7. Apply issue #12 continuously as a quality policy, with final closure after all promoted modules and exception paths satisfy the evidence gates.

## P0 - Regulated Security Boundary

- [x] Implement Spring Security resource-server configuration for public and internal APIs.
- [x] Validate OAuth2/OIDC JWT issuer, audience, scopes, expiry, and client binding.
- [x] Add DPoP proof validation for SDK/API calls.
- [x] Add mTLS enforcement at Kong and service-mesh boundaries.
- [x] Model CAAP/FAPI2 required controls as executable tests and pipeline gates.
- [x] Extend TPP, LFI, customer, internal operator, and Agent-FTE identity separation across all services and gateways.

## P0 - AI Data Protection

- [x] Add first-pass prompt and memory sanitizer for EID, IBAN/account references, emails, phones, and amount fields.
- [x] Sanitize Kafka Open Finance event payloads before agent dispatch.
- [x] Sanitize user prompts, retrieved memory history, and model responses before persistence.
- [x] Replace regex-only sanitization with structured JSON field classification for Open Finance payloads.
- [x] Add irreversible token mapping and deterministic reconstruction for approved downstream execution.
- [x] Add prompt-injection, context-poisoning, and raw-PII regression corpus.
- [x] Wire the probabilistic-to-deterministic sandwich analyzer into `ModelAgnosticHarness` response handling before memory persistence.
- [ ] Extend the sandwich analyzer into MCP tool execution, concrete OpenAPI/MCP schema validation, memory-write admission, and regulated side-effect enforcement.

## P0 - Consent And TPP Admission

- [x] Replace mock SCA status with consent state machine persistence.
- [x] Add consent expiry, revocation, re-authentication, and scope validation.
- [x] Replace in-memory consent repository with MongoDB-backed consent persistence and indexes.
- [x] Replace mock Keycloak credentials with real IdP client provisioning adapter.
- [x] Add TPP admission risk states, reviewer decisions, evidence capture, and audit trails.
- [ ] Add Keycloak Admin API integration test and secret-source binding for `opf.idp.provider=keycloak`.
- [x] Publish OpenAPI contracts for `/souq/tpps/*`, `/internal/sca/*`, and Open Finance resource APIs.
- [ ] Add OpenAPI contract validation and generated API docs to CI.

## P1 - API Platform And Kong

- [ ] Split Kong routes by Open Finance API family, partner portal, developer portal, and AI ingress.
- [ ] Add TPP-level quotas, rate limits, spike arrest, and replay protections.
- [ ] Add Kong audit logging with correlation IDs and consent IDs.
- [ ] Add developer portal API catalogue metadata and onboarding workflow states.
- [ ] Define error models and standards-aligned response envelopes.

## P1 - Platform Resilience

- [x] Implement mediator transactional outbox persistence and publisher.
- [ ] Add Kafka retry, DLQ, poison-message handling, and idempotency keys.
- [ ] Add Temporal retry policies, compensation paths, and long-running workflow observability.
- [ ] Define DR/BCP runbooks for Kafka, Temporal, MongoDB, Postgres, and gateway failure modes.
- [ ] Add pod disruption budgets, HPA, resource requests/limits, and network policies.

## P1 - Observability And Evidence

- [ ] Add OpenTelemetry tracing across gateway, cognitive, mediator, identity, and ACL services.
- [ ] Define SLO/SLI documents for availability, latency, consent completion, admission turnaround, and AI safety gates.
- [ ] Add model-route SLOs for deterministic, cache, local SLM, foundational LLM, vendor model, and HITL paths.
- [x] Add baseline semantic-cache HIT/MISS/STALE/BYPASS/WRITE telemetry at the harness boundary.
- [ ] Add structured audit events for security decisions, consent decisions, agent actions, and admin overrides.
- [ ] Generate CAB/ARB evidence packs from CI test, scan, and deployment outputs.
- [ ] Add log redaction tests and runtime log-sanitizer enforcement.
- [x] Replace ACL account-query console output with structured trace-linked provider and audit logs.

## P1 - Agent Economics And JVM Resilience

- [x] Create Agent Economy model, prompt optimization decision, draft token/cost planning estimate, and ROI formulas.
- [x] Add ADR-0004 for non-SPOF prompt optimization and Agent-FTE cost governance.
- [x] Add Agent Economy and CEC investment strategy diagrams with SVG/PNG renders.
- [ ] Capture actual model input/output tokens at the model-client boundary and persist them with W3C trace context, epoch, Jira epic, and Agent-FTE role.
- [x] Make Agent-FTE budget consumption atomic and concurrency-safe.
- [x] Add prompt optimization as a stateless harness/gateway policy with deterministic fallback templates.
- [x] Implement baseline semantic-cache gate before model routing with cache-key policy, deterministic embeddings, privacy scoping, freshness checks, telemetry, and write-back rejection.
- [ ] Replace local in-memory semantic-cache adapter with production `pgvector` adapter and persist route telemetry by W3C trace, epoch, Jira epic, and Agent-FTE role.
- [ ] Implement a shared MCP tool envelope for model-agnostic agent communication, side-effect classification, memory scope, route metadata, and HITL approval evidence.
- [ ] Add MCP contract tests for Claude Desktop, local SLM clients, deterministic test clients, and future private hosted model clients.
- [x] Add baseline probabilistic-to-deterministic sandwich decision primitive with unit tests.
- [ ] Add JVM sizing, heap, GC, thread pool, queue, Temporal worker, Kafka consumer, and graceful shutdown guidance to every OPF microservice HLD/LLD.
- [x] Replace placeholder identity resolution and console logging in implemented slices with principal mapping and structured trace-linked audit events.

## P2 - Governance And Delivery System

- [x] Add TDD and documentation evidence guardrail with PR checklist and CI verifier.
- [x] Refactor PUML/C4 diagrams, render SVGs, and verify markdown diagram references.
- [x] Expand Agent-FTE workforce catalogue to Agents 1-10 with OPF microservice, DevSecOps, data, SRE, and business architecture roles.
- [x] Create BaaS provider integration system design, LLD, C4 diagrams, ACL sequences, and CI/CD pipeline design.
- [x] Create ADR registry with status, owner, context, decision, consequences, and links to tests.
- [ ] Add threat models for Open Finance APIs, TPP onboarding, agent memory, and model/tool execution.
- [x] Add architecture conformance tests for module boundaries and banned dependencies.
- [x] Add CI workflows for Maven, npm, IaC validation, container scans, and documentation link checks.
- [x] Implement first typed BaaS provider ACL account-query slice with DDD records, ports/adapters, business/technical exception handling, silver-copy fallback, trace/epoch evidence, and 86% TDD coverage gate.
- [x] Implement second typed BaaS provider ACL provider-payment slice with idempotency key validation, business/technical failure mapping, structured trace/epoch evidence, and 86% TDD coverage gate.
- [x] Extend the 86% JaCoCo coverage gate to `ai-patterns` and `identity-access` (`mediator-layer` gated at 98.45%).
- [x] Create release checklist aligned to CAB, CEC, risk, audit, and compliance sign-off.
- [x] Add Agent-FTE RACI matrix for employed agents, document ownership, SDLC evidence outputs, and HITL accountability.
- [x] Add dedicated functional and non-functional requirement baselines for HLD, ARB, CAB, and executive presentation alignment.

## Completed Evidence Log

- 2026-07-02: `identity-access/party-data-service` added `ApiSecurityConfig`, `OpenFinanceJwtAuthenticationConverter`, and `JwtClaimAuthorizationManager` to enforce stateless JWT resource-server gates for `/internal/sca/**`, `/internal/keycloak/provision`, `/souq/tpps/**`, and `/open-banking/v3.1/aisp/accounts`. Tests cover unauthenticated access, wrong identity family, missing scope, issuer, audience, expiry, client binding, and fail-closed decoder configuration.
- 2026-07-04: `ai-patterns` added `AgentFteCatalog` and expanded the employed workforce to 10 Agent-FTEs. Tests cover catalogue size, Agents 6-10 requested specialisms, Agent5 SRE/DORA collaboration with Agent7, onboarding of 10 memory profiles, and seeded identities for Agents 6-10.
- 2026-07-05: Added BaaS provider integration design documents and PlantUML diagrams covering OPF/IDAP controllers, mediator/outbox, typed ACL ports, BaaS provider account/loan/payment/risk APIs, resource access, payment submission, and CI/CD gates.
- 2026-07-05: Expanded `SdlcArchitectureWorkflow` into the full PRD/BRD-to-production agentive SDLC flow, added workflow/activity routing tests, created the ADR registry, W3C traceability design, DevSecOps pipeline workflow, Slack/Jira/Confluence HITL design, and rendered Agentive SDLC diagrams.
- 2026-07-05: Added epoch traceability fields (`epochSeconds`, `epochMillis`, `occurredAt`) to the SDLC traceability workflow prompt, tests, W3C traceability design, ADRs, CAB evidence requirements, CI evidence manifest, and Agentive traceability diagrams.
- 2026-07-05: Added [Agent-FTE RACI Matrix](agent_fte_raci_matrix_v4.md) covering employed agent lifecycle governance, project document ownership, SDLC evidence outputs, and HITL accountability rules.
- 2026-07-05: Added [Functional Requirements](functional_requirements_v4.md) and [Non-Functional Requirements](non_functional_requirements_v4.md), linked them from the master index and RACI matrix, and standardized current materials on CBUAE Open Finance naming.
- 2026-07-05: Produced the CEC / executive-to-HLD presentation pack, regenerated the final PowerPoint contact sheet, and documented presentation fixes and validation in `outputs/opf_agentive_platform_v4_cec_hld_fixes_and_validation.md`.
- 2026-07-05: Renamed provider integration documents, C4/sequence/CI-CD diagrams, rendered assets, and presentation content to use `BaaS provider` consistently across repository text, filenames, diagram renders, and PowerPoint XML.
- 2026-07-05: Added [Agent Economics](agent_economics_v4.md), [Architecture Quality Review](architecture_quality_review_v4.md), ADR-0004, Agent Economy control-loop diagrams, and CEC investment strategy diagrams to clarify prompt optimization, token/cost estimation, ROI, JVM/12-factor hardening, and production-readiness gates.
- 2026-07-05: Re-rendered all PlantUML SVG/PNG artifacts, reran deck overflow and package naming checks, and passed the full Maven test reactor.
- 2026-07-05: Added [AI-Native MCP Agent Communication](ai-native.md), a model-agnostic MCP/harness communication contract, new C4-style communication diagram, and documentation references across README, MCP, HLD, technology, API anatomy, SDLC, delivery standard, and agent-native requirements.
- 2026-07-05: Added Agent-FTE component demand timing and ADM/SDLC role sequence diagrams with documentation updates showing eager-demand, on-demand, load-demand, SDLC, and ADM agent participation.
- 2026-07-05: Marked `docs/ai-native-pillars.md` and `docs/ai-native.md` as the paired AI-native architecture bibles: strategic principles and runtime communication contract.
- 2026-07-05: Updated CODEX, ARB, CAB, HLD, LLD, system, API/anatomy, data, integration, ACL, ADR, and PlantUML references for AI-native bibles, agent demand timing, ADM/SDLC sequencing, BaaS provider language, data lifecycle, and refreshed SVG/PNG render expectations.
- 2026-07-05: Promoted AI Security into first-class visuals by adding the AI Security Control Plane diagram, updating cognitive, MCP communication, HLD, CODEX, system, API anatomy, AI-native bible, and governance visuals, and refreshing executive deck slide 9 with an explicit AI Security control-plane view.
- 2026-07-05: Added the probabilistic-to-deterministic sandwich model with Java decision primitive, harness integration in `ModelAgnosticHarness`, unit tests, PlantUML component and sequence sources, SVG/PNG renders, and documentation references across CODEX, HLD, LLD, API anatomy, system architecture, technology, FR/NFR, ARB/CAB, delivery, traceability, AI-native bibles, and diagram catalogue.
- 2026-07-06: Implemented the deterministic reuse / semantic cache gate in `ai-patterns`: `SemanticCacheGate`, `SemanticCachePolicy`, deterministic embedding generation, privacy-scoped cache keys, in-memory store adapter, telemetry port, harness integration, TDD coverage, UML component/sequence views, and refreshed documentation.
- 2026-07-10: Implemented the first DDD/hexagonal BaaS provider ACL account-query slice in `anti-corruption-layer`: `ProviderAccountAclController`, `QueryProviderAccountUseCase`, `ProviderAccountQueryService`, typed command/result/domain records, `BaaSProviderAccountPort`, `SilverCopyAccountPort`, `AclAuditPort`, structured audit adapter, 12-factor resilience properties, business and technical exception paths, fresh silver-copy fallback, and tests.
- 2026-07-10: Upgraded JaCoCo to 0.8.15 for the coverage-gated Java slices and enforced the 86% instruction coverage rule for `cognitive-layer`, `anti-corruption-layer`, and `opf-nebras-java-sdk`. Measured coverage: 96.69%, 87.40%, and 95.45%; full Maven reactor `mvn verify` passed.
- 2026-07-10: Added the OPF ACL Tactical DDD Model diagram, updated ACL/BaaS provider C4 component diagrams, rendered SVG/PNG outputs, and refreshed HLD, LLD, integration, delivery, architecture-quality, agent-workforce, ADR, and diagram-catalogue documentation.
- 2026-11-18: Completed TOGAF 10 ADM Cycle Review ([`togaf_adm_cycle_review_v4.md`](togaf_adm_cycle_review_v4.md)), created root [`BACKLOG.md`](../BACKLOG.md) and [`TODO.md`](../TODO.md) aligned to `#1`–`#12`, appended `.gitignore` compile/runtime guardrails, aligned all 6 modules on Java 26 JVM runtime (`21` bytecode target, ByteBuddy `1.17.5`, JaCoCo `0.8.15` passing `mvn verify`), and added [`TOGAF_ADM_Cycle_v4.svg`](diagrams/rendered/TOGAF_ADM_Cycle_v4.svg).
- 2026-11-29: Implemented Wave 1 (P0) and Wave 2 (P1) hexagonal DDD/TDD slices across 5 Java modules: (1) RFC 9449 `DpopProofValidator` + `DpopProofValidatorTest` in `identity-access/party-data-service` and hexagonal `PrincipalResolverPort` + `JwtPrincipalResolverAdapter` replacing placeholder `"userId-1234"` in `cognitive-layer/FetchAccountsService`; (2) `StructuredOpenFinanceSanitizer`, `PiiTokenVault`, `SemanticCachePolicy` hardening, and `AiSecurityRegressionCorpusTest` in `ai-patterns`; (3) typed MongoDB `@Document`/`@Indexed` models (`PartyProfileDocument`, `ConsentDocument`, `TppApplicationDocument`), repositories, and conditional adapters (`opf.persistence.mode=mongodb`) in `identity-access/party-data-service`; (4) pure-domain hexagonal transactional outbox (`PaymentCommand`, `OutboxEvent`, `PaymentCommandService`, idempotency deduplication, retry/DLQ transitions, `MediatorOutboxTest`) plus 86% JaCoCo `0.8.15` gate in `mediator-layer`; (5) per-role `ReentrantLock` concurrency-safe `FteCostOptimizer` (`FteCostOptimizerConcurrencyTest`) and stateless `PromptOptimizationPolicy` in `ai-patterns`; (6) second typed DDD BaaS ACL slice for provider payment submission (`SubmitProviderPaymentUseCase`, `ProviderPaymentService`, `BaaSProviderPaymentAdapter`, `ProviderPaymentAclController`) in `anti-corruption-layer`. Full reactor `mvn clean verify` passed (159 tests, 0 failures; JaCoCo instruction coverage: `cognitive-layer` 96.40%, `mediator-layer` 98.45%, `anti-corruption-layer` 96.17%, `opf-nebras-java-sdk` 95.45%), hexagonal domain boundary check passed (`0` forbidden imports), change-evidence unit tests passed (5/5), and Markdown link check passed (`0` broken links).
- 2026-12-03: Implemented `OPF4-T01` (`OPF-6`) mTLS enforcement at Kong/mesh boundaries and CAAP/FAPI 2.0 executable CI compliance tests: added `mtls-auth` (`STRICT` revocation, full chain, HTTPS-only routes) in `infrastructure/sandbox/kong/kong.yml`; upgraded `infrastructure/openshift/04-istio-routing.yaml` to port 443 `MUTUAL` TLS + port 80 HTTPS redirect and added `infrastructure/openshift/05-mtls-mesh-policy.yaml` (`PeerAuthentication: STRICT`, `DestinationRule: ISTIO_MUTUAL`, SPIFFE `AuthorizationPolicy`); added RFC 8705 `MtlsCertificateBindingValidator` wired into `JwtClaimAuthorizationManager` and `ApiSecurityConfig`; added `MtlsCertificateBindingValidatorTest` and `CaapFapi2ExecutableComplianceCiTest` (executed by CI `java-tdd`); documented controls and Mermaid sequence diagram in [mTLS Enforcement & CAAP / FAPI 2.0 Executable CI Controls](mtls_caap_fapi2_controls_v4.md).
- 2026-12-04: Closed `OPF-4` Definition-of-Done coverage gaps: expanded `scripts/test_verify_change_evidence.py` from 5 to 10 tests lifting `scripts/verify_change_evidence.py` trace line coverage from 71.56% (78/109) to 99.08% (108/109); added TDD unit tests in `ai-patterns` and `identity-access/party-data-service` and enforced JaCoCo `0.86` line and instruction coverage gates in both `pom.xml` files (`ai-patterns` 91.54% line / 91.99% instruction; `party-data-service` 90.08% line / 89.03% instruction; aggregate Java line coverage lifted from 81.20% to 92.05%, 2986/3244 lines).
- 2026-12-09: Implemented `OPF4-T02` (`OPF-7`) five-family (`TPP`, `LFI`, `CUSTOMER`, `INTERNAL_OPERATOR`, `AGENT_FTE`) identity separation across all remaining gateways and services: added Kong route-level `acl` consumer group allowlists for `ai-cognitive-layer`, `opf-party-data-service`, `opf-anti-corruption-layer`, and `opf-ai-patterns-fte` (`infrastructure/sandbox/kong/kong.yml`); added Istio `RequestAuthentication` and per-service `AuthorizationPolicy` manifests with `request.auth.claims[opf_identity_type]` conditions across all 5 workloads (`infrastructure/openshift/05-mtls-mesh-policy.yaml`); extended `party-data-service` `ApiSecurityConfig` for `CUSTOMER` SCA consent authorization and `/portal/sandbox/**` isolation; added fail-closed runtime identity-separation filters and pure-domain policies in `cognitive-layer` (`CognitiveIdentitySeparationFilter`), `anti-corruption-layer` (`AclIdentitySeparationFilter`), `ai-patterns` (`FteIdentitySeparationFilter` with HITL separation of duties blocking `AGENT_FTE` self-approval), and `mediator-layer` (`MediatorIdentityPolicy`); added executable CI gateway/mesh compliance gate `caapInfraGate04_verifiesCrossGatewayAndMeshIdentitySeparationPolicies` and documented the matrix in [Cross-Gateway & Microservice Identity Separation Controls](identity_separation_controls_v4.md).
- 2026-12-13: Closed `OPF-18.14` (`OPF-62`, `OPF4-US-014`): documented the Spring Boot `4.1.3` / Java 25 LTS close-out merge ledger (`#56` `cca66cf3`, `#62` `b20f2880`, `#63` `f2f3c8ff`, `#64` `63abbb7e`, `#65` `c108f437`, `#66` `7c7cae55`, `#67` `926e52a`, `#68` `eaab986`, `#69` `806a206`, `#70` `9a8d09e`, `#71` `54d19ac0`), recorded rollback baseline `pre-sb4` (`2a487587`) and revert steps in [Spring Boot 4 Rollback Runbook](runbooks/spring-boot-4-rollback-runbook-v4.md), reconciled `ADR-0015` (`PR #23`), and added `scripts/validate_sb4_closeout.py` + `scripts/test_validate_sb4_closeout.py` into CI (`OPF-59` waits upstream for Boot `4.2.1`; `OPF-61` deferred).
- 2026-12-17: Added `OPF-33` `OF-J3` Corporate Payroll & Supplier Batch (`BulkPayrollService`, `BulkPayrollController`, `BulkIoBudgetTest`, `OfJ3PayrollBatchJourneyTest`, `BulkPayroll.tsx`, OpenAPI 3.1, Kong `/open-banking/v3.1/bulk`, and `regression/MVP-3.manifest`). Scale & Volume DoD: Layer 1 (`OPF_BULK_MAX_ITEMS=50` query/latency budget in `BulkIoBudgetTest`), Layer 2 (production-scale nightly k6 batch soak tracked under Kaneo `OPF-37` before general release), and Layer 3 (`OPF_BULK_ENABLED` fail-closed `503 BULK_FEATURE_DISABLED` kill switch paired with staged `1% -> 10% -> 100%` canary flag progression and automated SLO rollback).
- 2026-12-17: Added `OPF-33` `OF-J4` Insurance Comparison to Issuance (`InsuranceOrchestrationService`, `InsuranceController`, `AesGcmInsurancePayloadCipherAdapter`, `InsuranceIoBudgetTest`, `OfJ4InsuranceJourneyTest`, `InsuranceHub.tsx`, OpenAPI 3.1, Kong `/open-banking/v3.1/insurance`, and `regression/MVP-3.manifest`). Guardrails: `CUSTOMER`/`INTERNAL_OPERATOR` human-only quote acceptance (`AGENT_FTE`/`TPP` `403`), AES-256-GCM JWE premium encryption, HMAC-SHA256 CloudEvents issuance webhooks. Scale & Volume DoD: Layer 1 (`OPF_INSURANCE_MAX_ITEMS=50` query/latency budget in `InsuranceIoBudgetTest`), Layer 2 (nightly k6 volume/soak tracked under `OPF-37`), and Layer 3 (`OPF_INSURANCE_ENABLED` `503` kill switch + `1% -> 10% -> 100%` canary flag + automated rollback).
- 2026-12-17: Added `OPF-33` `OF-J5` FX Remittance (`OF-17`, Nebras `v2.2`: `FxRemittanceService`, `FxRemittanceController`, `FxIoBudgetTest`, `OfJ5FxRemittanceJourneyTest`, `FxRemittanceHub.tsx`, OpenAPI 3.1, Kong `/open-banking/v3.1/fx`, and `regression/MVP-3.manifest`). Guardrails: `OPF_FX_HITL_THRESHOLD_AMOUNT=50000.00` server-side HITL hold (`202 AWAITING_HITL`), human-only approval (`AGENT_FTE`/`TPP` `403`), optimistic CAS settlement. Scale & Volume DoD: Layer 1 (`OPF_FX_MAX_ITEMS=50` & `OPF_FX_MAX_SINGLE_AMOUNT=250000.00` in `FxIoBudgetTest`), Layer 2 (nightly k6 volume/soak tracked under `OPF-37`), and Layer 3 (`OPF_FX_ENABLED` `503` kill switch + `1% -> 10% -> 100%` canary flag + automated rollback).
- 2026-12-17: Added `OPF-37` (`[TEST-P1-15]` pairing with `OPF-31`): executable `OF-J1..J5` Al Tareq conformance & buddy-testing suite (`AlTareqConformanceHarness`, `OfJ1ToJ5AlTareqConformanceSuiteTest`, `GET /portal/sandbox/conformance`, OpenAPI 3.1, and `regression/MVP-3.manifest`), proving end-to-end `OF-J1..J5` FAPI 2.0/mTLS/JWT compliance and a 25-iteration FX Layer 2 burst latency check in CI.
- 2026-12-17: Added `OPF-29` (`[OF-21]`): signed TPP webhook subscriptions & delivery retry/DLQ notifications (`WebhookNotificationService`, `WebhookNotificationController`, AsyncAPI 3.0 `opf-v4-webhook-notifications-asyncapi-3.0.yaml`, OpenAPI 3.1, Kong route, `webhookWorkflow.ts`, and `regression/MVP-3.manifest`) with Scale Layers 1–3 (`OPF_WEBHOOK_MAX_ITEMS`, `OPF_WEBHOOK_MAX_RETRY_ATTEMPTS`, `OPF_WEBHOOK_ENABLED`) and dry-run HMAC-SHA256 transport.
- 2026-12-17: Added `OPF-27` (`[OF-04]`): Trust Framework participant directory, Software Statement Assertion (SSA) verifier, idempotent role-scoped Dynamic Client Registration (`BDSP`, `BSIP`, `INSURANCE`), cross-role negative guards, CloudEvents outbox (`TrustFrameworkDcrService`, `TrustFrameworkDcrController`, AsyncAPI 3.0 `opf-v4-trust-framework-dcr-asyncapi-3.0.yaml`, OpenAPI 3.1, Kong `developer-portal-trust-framework-route`, `trustFrameworkWorkflow.ts`, and `regression/MVP-3.manifest`) with Scale Layers 1–3 (`OPF_DCR_MAX_ITEMS`, `OPF_DCR_ENABLED`).
- 2026-12-17: Extended `OPF-36` (`[OF-DASH-UI]` / `P1-23`): Open Finance operational KPIs (consent volume, revocation rate, TPP onboarding funnel, payment telemetry, dispute count, API conformance status) and P1-23 CI Test Health summary/tile (`DashboardTelemetryService`, `DashboardTelemetryController`, `InMemoryDashboardTelemetryAdapter`, OpenAPI 3.1, `dashboardHealthWorkflow.ts`, `Dashboard.tsx`, responsive `index.css` `360px`..`1440px` + light/dark mode, and `regression/MVP-3.manifest`) with Scale Layers 1–3 (`OPF_DASHBOARD_MAX_ITEMS`, `OPF_DASHBOARD_ENABLED`).
- 2026-12-17: Extended `OPF-31` (`[OF-24]`): parameterized OpenAPI 3.1 release conformance & buddy-testing execution runner across `R2`, `v2.1`, and `v2.2` (`ConformanceReleaseService`, `Of24ConformanceController`, `Of24OpenApiReleaseConformanceTest`, OpenAPI 3.1, `conformanceWorkflow.ts`, and `regression/MVP-3.manifest`) with idempotency, conflict `409`, and Scale Layers 1–3 (`OPF_CONFORMANCE_MAX_ITEMS`, `OPF_CONFORMANCE_ENABLED`).
- 2026-12-17: Closed `OPF-78` (V4 slice, Dependabot `#166` / `#167`): exact-pinned `minimatch@11.0.13` (`GHSA-3924-r96c-gp9w`) in `presentation-layer/developer-portal` and `presentation-layer/internal-hitl-dashboard`, regenerated lockfiles, and raised `test_portal_lockfile_sync.py` floor to `(11, 0, 13)`.
