# OPF-130: Open Finance Consent Scope Validation & Fail-Closed Token Enforcement — Idempotency (Follow-Up 1)

- **Card**: `OPF-130` (`UC-OPF-03` / `OPF-FS-03` / `OPF-F11`, TaskId `izq73dh65ba934lv03yvbmq1`, Band `S3`, RoutingTier `T4`)
- **Choreography Reference**: [`docs/system_architecture_v4.md`](../system_architecture_v4.md)
- **Gherkin**: [`opf/opf_consent_scope_enforcement_followup_1.feature`](../../opf/opf_consent_scope_enforcement_followup_1.feature)
- **Related Slices**: [`opf-134-consent-scope-enforcement-audit-trail-v4.md`](./opf-134-consent-scope-enforcement-audit-trail-v4.md), [`opf-131-payment-initiation-consent-binding-idempotency-v4.md`](./opf-131-payment-initiation-consent-binding-idempotency-v4.md)
- **Functional Size (COSMIC / ISO 19761)**: `9 CFP` (`FP1` Consent scope authorization check `5 CFP`, `FP2` Out-of-scope rejection and audit `4 CFP`; Story Points: `3 SP`, velocity-only).

## Implemented Hexagonal Slice (`identity-access/party-data-service`)
- **Pure Java 25 LTS Domain Model** (zero Spring/Jakarta/Kafka/Temporal imports):
  - `ConsentScopeIdempotencyRecord`: immutable client-scoped idempotency record binding `decisionId`, `(clientId, idempotencyKey)`, canonical `ConsentScope` payload SHA-256 `payloadFingerprint`, `originalDecision`, `originalAuditId`, `originalAuditHash`, and immutable `balanceSnapshot`; enforces fail-closed `Idempotency-Key` validation (`non-blank`, `<= 128` chars, control/CRLF-free).
  - `ConsentScopeEnforcementDecision`: extended `Outcome` enum with `IDEMPOTENT_REPLAY` alongside `GRANTED` and `DENIED`.
  - `ConsentScopeEnforcementException`: extended fail-closed exception with `conflict` classification distinguishing HTTP `409 Conflict` (`IDEMPOTENCY_PAYLOAD_CONFLICT`) from HTTP `403 Forbidden` (out-of-scope, expired/revoked consent, token binding/expiry/mismatch, malformed key).
- **Atomic Outbound Port & Single-Domain Application Service**:
  - `ConsentScopeIdempotencyPort` / `InMemoryConsentScopeIdempotencyAdapter`: synchronized client-isolated (`clientId::idempotencyKey`) atomic `resolveOrComputeAtomically` contract preventing cross-TPP decision harvesting, race-condition duplicate primary decisions, and duplicate downstream `AispDataPort` reads on idempotent replay.
  - `EnforceConsentScopeUseCase` / `ConsentScopeEnforcementService`: preserves all OPF-134 non-idempotent methods and adds `enforceScopeIdempotent(...)` and `enforceAndReadBalancesIdempotent(...)`; executes fail-closed token & consent validation **before** idempotency resolution so revoked/expired consents, expired/unbound tokens, and out-of-scope requests always fail closed (`HTTP 403`) with zero idempotency-store corruption and an appended SHA-256 hash-chained `DENIED` audit entry.
- **Web & Security Adapters**:
  - `ConsentScopeEnforcementController`: supports optional `Idempotency-Key` on both `POST /open-banking/v3.1/aisp/consents/{consentId}/enforce` and `GET /open-banking/v3.1/aisp/consents/{consentId}/accounts/{accountId}/balances` under `openFinanceAispManager` in `ApiSecurityConfig`, returning `X-Idempotent-Replay: false|true`, `X-Idempotency-Key`, and `X-Audit-Chain-Hash` headers; maps `IDEMPOTENCY_PAYLOAD_CONFLICT` to HTTP `409 Conflict` and all other enforcement denials to HTTP `403 Forbidden` with `code`, `message`, `auditId`, and `auditHash`.
  - `PartyCapacityConfig`: wires `ConsentScopeIdempotencyPort` into `EnforceConsentScopeUseCase`.

## TDD & Verification Evidence
- **RED-before-GREEN**: Gherkin feature (`opf/opf_consent_scope_enforcement_followup_1.feature`), Cucumber runner (`Opf130ConsentScopeIdempotencyCucumberRunnerTest`), scenario driver (`Opf130ConsentScopeIdempotencyScenarioDriver`), unit suite (`ConsentScopeEnforcementIdempotencyServiceTest`), and WebMvc suite (`ConsentScopeEnforcementIdempotencyControllerTest`) committed and verified failing (`test-compile` RED) in commit `9e04f1b` prior to the GREEN implementation commit.
- **Cumulative Regression & Manifest**: [`regression/MVP-3.manifest`](../../regression/MVP-3.manifest) verified `PASS` (`junit=76`, `node=11`, `0` deleted/skipped/weakened tests; `party-data-service` `240` tests, `0` failures/errors/skipped).
- **JaCoCo Coverage Gate (`>= 85%` bundle & per-module, `>= 86%` `party-data-service`)**:
  - `identity-access/party-data-service`: LINE `92.01%` (`4501/4892`), INSTRUCTION `91.32%` (`22559/24704`)
    - `ConsentScopeEnforcementService`: LINE `100.00%` (`195/195`), BRANCH `100.00%` (`56/56`), INSTRUCTION `100.00%` (`926/926`)
    - `ConsentScopeIdempotencyRecord`: LINE `100.00%` (`25/25`), BRANCH `100.00%` (`16/16`), INSTRUCTION `100.00%` (`152/152`)
    - `InMemoryConsentScopeIdempotencyAdapter`: LINE `100.00%` (`13/13`), BRANCH `100.00%` (`4/4`), INSTRUCTION `100.00%` (`66/66`)
    - `ConsentScopeEnforcementException`: LINE `100.00%` (`12/12`), INSTRUCTION `100.00%` (`36/36`)
    - `ConsentScopeEnforcementDecision` / `Outcome`: LINE `100.00%`, INSTRUCTION `100.00%`
    - `ConsentScopeEnforcementController`: LINE `98.65%` (`146/148`), INSTRUCTION `98.76%` (`718/727`)
  - `ai-patterns`: LINE `91.37%` (`1843/2017`), INSTRUCTION `92.13%`
  - `cognitive-layer`: LINE `93.80%` (`333/355`), INSTRUCTION `94.74%`
  - `mediator-layer`: LINE `98.44%` (`316/321`), INSTRUCTION `98.18%`
  - `anti-corruption-layer`: LINE `93.86%` (`581/619`), INSTRUCTION `94.88%`
  - `opf-nebras-java-sdk`: LINE `93.10%` (`54/58`), INSTRUCTION `86.89%`
- **Dependency Feature-Adoption Gate (Spring Boot 4.2.1)**: [`spring-boot-4-2-diff-and-adoption-report-v4.md`](./spring-boot-4-2-diff-and-adoption-report-v4.md) and `validate_sb42_feature_adoption.py` (`PASS services=5 scenarios=13`).

## BIAN Single-Domain Transaction & Idempotency Compliance
- **Owning BIAN Service Domain**: Open Finance Consent & Party Access (`identity-access/party-data-service`), single-domain boundary with zero cross-module POM or package imports (`validate_module_boundaries.py`: `cross_violations=0`, `new_hex_violations=0`).
- **Explicit Control Record Lifecycle**: `ConsentStatus` (`AWAITING_AUTHORISATION`, `AUTHORISED`, `REVOKED`, `EXPIRED`) evaluated fail-closed on every request prior to idempotency replay.
- **Atomic Client-Scoped Idempotency**: `(clientId, idempotencyKey)` resolved atomically with canonical SHA-256 `payloadFingerprint`; replay returns original `decisionId`, `originalAuditId`, and `balanceSnapshot` with zero duplicate side effects; conflicting payloads return HTTP `409 Conflict` with zero state corruption.
- **Tamper-Evident Audit**: Every `GRANTED`, `IDEMPOTENT_REPLAY`, and `DENIED` transition appends to the SHA-256 hash-chained `ConsentScopeAuditPort` log.

## Twelve-Factor Compliance Table
| Factor | Status | Evidence |
|---|---|---|
| I. Codebase | PASS | Single repository (`COPUR/OPF_Agentive_Platform_V4`), no environment-specific behavior forks |
| II. Dependencies | PASS | Maven `pom.xml` + enforcer Java `[25,)` + banned legacy deps (`validate_ci_build_hardening.py` PASS) |
| III. Config | PASS | All endpoints, ports, security issuers/audiences externalized via env placeholders (`validate_service_capacity_12factor.py` PASS) |
| IV. Backing Services | PASS | MongoDB/IdP attached via env URIs; hexagonal ports (`ConsentRepositoryPort`, `ConsentScopeAuditPort`, `ConsentScopeIdempotencyPort`) |
| V. Build, Release, Run | PASS | Immutable Maven build separated from runtime; SHA-pinned CI workflows (`validate_ci_build_hardening.py` PASS) |
| VI. Processes | PASS | Stateless `SessionCreationPolicy.STATELESS` OAuth2 resource server; domain state abstracted behind repository ports |
| VII. Port Binding | PASS | `server.port: ${PORT:...}` with Spring Boot 4.2 `server.request.header.forwarded.strategy: framework` |
| VIII. Concurrency | PASS | Java 25 virtual threads enabled; synchronized atomic idempotency and hash-chain ports verified under 8-thread contention |
| IX. Disposability | PASS | `server.shutdown: graceful`, liveness/readiness probes, idempotent request replay (`validate_service_capacity_12factor.py` PASS) |
| X. Dev/Prod Parity | PASS | Spring Boot 4.2.1 + Java 25 LTS across local and CI (`validate_java_lts_boot4.py` PASS) |
| XI. Logs | PASS | Structured stdout/stderr logging only; zero `System.out`/`System.err`/file appenders (`validate_service_capacity_12factor.py` PASS) |
| XII. Admin Processes | PASS | Validation and governance executed as standalone CLI scripts under `scripts/` |

## Debt Clearance & Independent Audit Prompt (Gate B)
- **Debt Addressed**:
  - `DEBT-OPF-5F0F89BC` (`gate_b:ci_failed`): All 6 Java modules, cumulative `MVP-3.manifest`, Python validators + coverage (`>= 85%`), OpenAPI/Kong/K8s/STRIDE/CAB-ARB/SB4.2/CI-hardening checks verified green locally; free-only runner config preserved.
  - `DEBT-OPF-138A90D5` (`gate_b:coverage_below_85`): Verified `>= 85%` bundle-wide and per-module across all 6 Java modules (`91.37%`–`98.44%` LINE), `100.00%` LINE/BRANCH on `ConsentScopeEnforcementService`, `100.00%` LINE on all new OPF-130 domain/adapter classes, and `>= 85%` across Python validator targets.
  - `DEBT-OPF-11DDF676` (`gate_b:independent_audit_missing`): Complete traceability (`UC-OPF-03 -> OPF-FS-03 -> OPF-F11 -> opf/opf_consent_scope_enforcement_followup_1.feature -> OPF-130`), RED-before-GREEN commit evidence, BIAN + Twelve-Factor compliance matrices, and measured coverage recorded for independent architect review.
- **Independent Review Request**: Ready for independent Gate B audit by the designated architect and owner approval (strict anonymity preserved; zero self-approval, merge, deploy, or restart performed by the delivery agent).
