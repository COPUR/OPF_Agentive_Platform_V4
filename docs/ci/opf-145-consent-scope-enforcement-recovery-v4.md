# OPF-145: Open Finance Consent Scope Validation & Fail-Closed Token Enforcement — Recovery (Follow-Up 9)

- **Feature Card:** `OPF-145` (`UC-OPF-03` / `OPF-FS-03` / `OPF-F11`, TaskId `axg9aatmgnqxw8uz16hfe7ey`, Band `S3`, CapabilityTier `high`)
- **Choreography Reference:** [`docs/system_architecture_v4.md`](../system_architecture_v4.md)
- **Gherkin Specification:** [`opf/opf_consent_scope_enforcement_followup_9.feature`](../../opf/opf_consent_scope_enforcement_followup_9.feature)
- **Functional Size (COSMIC / ISO 19761):** `9 CFP` (`2 E + 3 R + 2 W + 2 X`: `FP1` Consent scope authorization check `5 CFP`, `FP2` Out-of-scope rejection and audit `4 CFP`; separate squad estimate `3 SP`)

---

## 1. AIDLC & BDAT Phase Traceability

### Inception
- **I1 Intention:** Make Open Finance consent scope validation, balance retrieval, atomic revocation, and compliance audit persistence resilient to transient downstream failures inside the single-domain `identity-access/party-data-service` hexagonal boundary while strictly preserving fail-closed security semantics.
- **I2 Requirements & Vision:**
  - Transient downstream failures on `CONSENT_REPOSITORY`, `AISP_DATA_PORT`, or `CONSENT_AUDIT_PORT` recover automatically within a bounded retry ceiling (`opf.consent.recovery.max-attempts`, `1..5`, default `3`) with zero duplicate audit entries.
  - Persistent downstream outages trip per-dependency circuit breakers (`CLOSED` -> `OPEN`) after `opf.consent.recovery.circuit-failure-threshold` consecutive exhausted failures, fast-failing subsequent calls with `0` downstream attempts, HTTP `503 Service Unavailable`, and `Retry-After` headers.
  - After `opf.consent.recovery.circuit-open-seconds` cooldown, the circuit transitions to `HALF_OPEN` with a strict bounded probe cap (`opf.consent.recovery.half-open-max-probes`, default `1`) to prevent post-recovery dogpiles; a successful probe closes the circuit, while a failed probe immediately re-opens it.
  - **Fail-closed security precedence:** Policy denials (HTTP `403`), stale CAS conflicts (HTTP `409`), and permanent 404 lookups are never retried and never trip circuit breakers. Persistent compliance audit failures fail closed (`AUDIT_PERSISTENCE_UNAVAILABLE`, HTTP `503`) so unaudited grants are never emitted.
- **I3 Business Architecture (BDAT Business View):** Protects regulated CBUAE Open Finance AISP consent journeys (`UC-OPF-03` / `OPF-FS-03` / `OPF-F11`) against brief infrastructure hiccups without compromising zero-trust consent enforcement or tamper-evident audit continuity.
- **I4 Data Architecture (BDAT Data View):** Pure Java 25 immutable domain models `ConsentRecoveryPolicy`, `RecoveryCircuitState`, `DownstreamRecoveryStatus`, `TransientDownstreamFailureException`, and `ConsentScopeRecoveryUnavailableException` (zero Spring/Jakarta/framework imports in `domain/`). Every recoverable or fail-closed denial (when audit store is healthy) appends to the SHA-256 hash-chained `ConsentScopeAuditEntry` log (`GENESIS_HASH` root).
- **I5 Application Architecture (BDAT Application View):** Single-domain hexagonal application service `ConsentScopeEnforcementService` implementing `EnforceConsentScopeUseCase` (preserving all OPF-134 and OPF-139 signatures plus `getRecoveryStatus` / `getAllRecoveryStatuses`), wrapping each outbound port call in bounded retry + O(1) fixed-size per-dependency circuit breaker (`3` entries: `CONSENT_REPOSITORY`, `AISP_DATA_PORT`, `CONSENT_AUDIT_PORT`).
- **I6 Technology Architecture (BDAT Technology View):** Java 25 LTS (`--release 25`), Spring Boot `4.2.1`, Jakarta Bean Validation on `PartyModuleProperties.Consent.Recovery` (`opf.consent.recovery.*`), Twelve-Factor `${OPF_CONSENT_RECOVERY_*}` env placeholders in `application.yml`, RFC 9110 `Retry-After` + HTTP `503` handler on `ConsentScopeEnforcementController`, and authenticated `GET /open-banking/v3.1/aisp/consents/recovery-status` under existing `openFinanceAispManager` in `ApiSecurityConfig`.
- **I7 Governance:** Zero banned dependencies (`org.springframework.retry:*` remains banned), zero personal identity strings (owner/roles only), free self-hosted CI (`[self-hosted, linux, copur-free]`), PR targeting default branch only with zero merge/approve/deploy/restart.
- **I8 Gherkin / SDD-BDD Specification:** Recorded in [`opf/opf_consent_scope_enforcement_followup_9.feature`](../../opf/opf_consent_scope_enforcement_followup_9.feature) (`6` executable scenarios: `2` P0 scenarios + `4` domain-specific recovery scenarios backed by `Opf145ConsentScopeRecoveryCucumberRunnerTest`, `Opf145ConsentScopeRecoveryScenarioDriver`, `Opf145ConsentScopeRecoveryStepDefinitions`, and `Opf131PaymentConsentIdempotencyStepDefinitions`).

### Construction
- **C1 Spec-Driven Red-First TDD:**
  - **RED commit:** Committed `opf/opf_consent_scope_enforcement_followup_9.feature`, Cucumber runner/driver/step definitions, `ConsentScopeRecoveryTest`, `ConsentScopeRecoveryControllerTest`, and `PartyConfigValidationAndMigrationTest` recovery config assertions and verified RED failure prior to writing production code.
  - **GREEN commit:** Implemented pure Java 25 recovery domain types, bounded retry + circuit breaker orchestration in `ConsentScopeEnforcementService`, HTTP `503`/`Retry-After` and `/recovery-status` web adapter support in `ConsentScopeEnforcementController`, validated Twelve-Factor configuration in `PartyModuleProperties` / `PartyCapacityConfig` / `application.yml`, and this evidence document with zero deleted, skipped, or weakened tests.
- **C2 Quality, Coverage & I/O Budget Gates:**
  - Bundle-wide and per-module JaCoCo coverage verified `>= 85%` (`>= 86%` in `identity-access/party-data-service`, `>= 90%` in `com.xbank.opf.party.infrastructure.config.security`), and every OPF-145 added/modified class verified `>= 90%` LINE and INSTRUCTION coverage.
  - Layer 1 I/O budget gates verified in unit (`ConsentScopeRecoveryTest#enforcesBoundedRecoveryIoBudgetAndZeroFilesystemScansOnRequestPaths`) and BDD (`@recovery @io-budget`): bounded retry ceiling `<= 3` attempts per dependency, fixed 3-dependency circuit table, `< 500 ms` burst latency, and zero filesystem scans (`Files.walk`, `Files.list`, `java.io.File`).

### Operations
- **O1 Rollout & Rollback:** Backward-compatible 4-arg `ConsentScopeEnforcementService` constructor and sensible Twelve-Factor defaults (`3` attempts, `3` failure threshold, `30s` open window, `1` half-open probe) enable zero-downtime rollout and safe rollback without schema changes.
- **O2 Monitoring & Recovery Inspection:** `GET /open-banking/v3.1/aisp/consents/recovery-status` exposes real-time `CLOSED` / `OPEN` / `HALF_OPEN` state, consecutive failure counts, recovered call counts, fail-closed counts, and `nextProbeAt` timestamps under AISP OAuth2+mTLS protection.
- **O3 Change Governance:** PR opened targeting default branch with all Maven, cumulative MVP-3 manifest, Python validator, hexagonal boundary, and security gates green; zero merge, self-approval, deploy, or service restart performed.

---

## 2. BIAN Single-Domain Mapping

| Traceability Item | Mapping |
|---|---|
| Use Case / Feature Set / Feature | `UC-OPF-03` -> `OPF-FS-03` -> `OPF-F11` (`OPF-145`) |
| Owning BIAN Service Domain | Party Data / Open Finance Consent Access Management (`identity-access/party-data-service`) |
| Control Record | `Consent` (monotonic CAS `version`, states `AWAITING_AUTHORISATION`, `AUTHORISED`, `REVOKED`, `EXPIRED`) |
| BIAN Action Terms | `Request` (`enforceScope`, `enforceAndReadBalances`), `Control` (`revokeConsent`), `Retrieve` (`getAuditTrail`, `getRecoveryStatus`, `getAllRecoveryStatuses`) |
| Transaction / Consistency Boundary | Single-domain local atomic CAS (`ConsentRepositoryPort.compareAndSet`) + bounded 64-stripe lock + bounded retry/circuit recovery; zero XA/2PC or cross-domain locks |

---

## 3. Twelve-Factor Compliance Table

| Factor | Status | Evidence |
|---|---|---|
| I. Codebase | PASS | Single `COPUR/OPF_Agentive_Platform_V4` codebase; zero environment-specific branches in recovery logic |
| II. Dependencies | PASS | Zero new Maven or npm dependencies; `org.springframework.retry:*` remains banned by `maven-enforcer-plugin`; Java 25 LTS & Spring Boot `4.2.1` |
| III. Config | PASS | All recovery bounds externalized via `${OPF_CONSENT_RECOVERY_*}` in `identity-access/party-data-service/src/main/resources/application.yml` and Jakarta-validated in `PartyModuleProperties` (`scripts/validate_service_capacity_12factor.py` PASS) |
| IV. Backing services | PASS | MongoDB (`${MONGODB_URI}`) and OTLP (`${OTEL_EXPORTER_OTLP_ENDPOINT}`) remain attached resources behind outbound ports (`ConsentRepositoryPort`, `AispDataPort`, `ConsentScopeAuditPort`) |
| V. Build, release, run | PASS | Immutable Maven JAR built via `mvn verify`; zero build/install steps at container startup |
| VI. Processes | PASS | Stateless OAuth2 filter chain (`SessionCreationPolicy.STATELESS`); fixed 3-entry in-process circuit breaker holds zero session state |
| VII. Port binding | PASS | Binds `${SERVER_PORT:8081}` with `server.request.header.forwarded.strategy: framework` |
| VIII. Concurrency | PASS | Java 25 virtual threads (`spring.threads.virtual.enabled: true`), bounded 64-stripe locks, and thread-safe half-open probe permits preventing recovery dogpiles |
| IX. Disposability | PASS | Graceful shutdown (`30s`), zero blocking sleeps in retry loop, and fail-closed circuit/audit guarantees prevent partial or unaudited grants on interruption |
| X. Dev/prod parity | PASS | Identical hexagonal recovery contract across in-memory and MongoDB persistence adapters |
| XI. Logs | PASS | Unbuffered structured console stdout logging with W3C `traceId`/`spanId`; zero `System.out`/`System.err` or local log files |
| XII. Admin processes | PASS | Recovery diagnostics execute through authenticated FAPI2 API (`GET /open-banking/v3.1/aisp/consents/recovery-status`) with zero ad-hoc admin scripts |
