# OPF-139 / OPF-144: Open Finance Consent Scope Validation & Fail-Closed Token Enforcement — Concurrency (Follow-Up 7 & Gate B Rework)

- **Feature Card:** `OPF-139` (`UC-OPF-03` / `OPF-FS-03` / `OPF-F11`, TaskId `dac5sx94w36gay9uf397m18l`, Band `S3`, RoutingTier `T4`)
- **Cap-Rework Card:** `OPF-144` (`UC-OPF-03` / `OPF-FS-03` / `OPF-F11`, TaskId `kkpxpo185nwe8uatwudoa3ee`, PR `#135`, Band `S4`, RoutingTier `T4`)
- **Choreography Reference:** [`docs/system_architecture_v4.md`](../system_architecture_v4.md)
- **Gherkin Specification:** [`opf/opf_consent_scope_enforcement_followup_7.feature`](../../opf/opf_consent_scope_enforcement_followup_7.feature)
- **Functional Size (COSMIC / ISO 19761):** `9 CFP` (`2 E + 3 R + 2 W + 2 X`: `FP1` Consent scope authorization check `5 CFP`, `FP2` Out-of-scope rejection and audit `4 CFP`; separate squad estimate `3 SP`)
- **Debt Clearance:**
  - `DEBT-OPF-27E0A257` & `DEBT-OPF-E43C7690`: Replaced boilerplate-only Gherkin coverage with executable domain-specific concurrency, linearizable revocation, stale-version conflict, and I/O budget scenarios in `opf/opf_consent_scope_enforcement_followup_7.feature` wired to real Cucumber JVM step definitions (`Opf139ConsentScopeConcurrencyStepDefinitions`).
  - `DEBT-OPF-BAA98FBB`: Enforced explicit Layer 1 I/O budget gates (bounded 64-stripe lock table, `<= 1` repository read per request with zero N+1 loops, bounded balance page size `<= 50`, `< 500 ms` burst latency, and static verification of zero `Files.walk` / `Files.list` / `java.io.File` filesystem scans on request paths).
  - Prior carry-forward debt (`DEBT-OPF-5F0F89BC`, `DEBT-OPF-11DDF676`, `DEBT-OPF-138A90D5`): Remediated Gitleaks false-positive test correlation header (`X-FAPI-Interaction-ID` replaced with `"ix-139-02"`) in HEAD with a single-commit historical `.gitleaksignore` entry for commit `25f30e4` line 70 (preserving non-force push discipline), verified tamper-evident SHA-256 audit chain, and verified JaCoCo coverage `>= 85%` bundle-wide, per module, and per changed class.

---

## 1. AIDLC & BDAT Phase Traceability

### Inception
- **I1 Intention:** Make Open Finance consent scope validation, expiry evaluation, and revocation strictly linearizable and fail-closed under concurrent requests inside the single-domain `identity-access/party-data-service` hexagonal boundary.
- **I2 Requirements & Vision:** Concurrent AISP balance reads and scope enforcement calls must never observe granted access after atomic revocation, stale optimistic versions (`If-Match` / `expectedVersion`) must fail closed with HTTP `409 Conflict` and an audited hash-chain entry without state corruption, and concurrent expiry transitions must use atomic compare-and-set so committed revocations are never overwritten.
- **I3 Business Architecture (BDAT Business View):** Protects regulated Open Finance AISP consent journeys (`UC-OPF-03` / `OPF-FS-03` / `OPF-F11`) against TOCTOU revocation races and stale-version replays.
- **I4 Data Architecture (BDAT Data View):** Immutable Java 25 `Consent` record extended with monotonic `version` (`>= 0`, backward-compatible 7-arg constructor), persisted via `ConsentDocument.version`, paired with tamper-evident SHA-256 hash-chained `ConsentScopeAuditEntry` records (`GENESIS_HASH` root). Zero secrets or raw customer credentials persisted.
- **I5 Application Architecture (BDAT Application View):** Single-domain hexagonal ports `EnforceConsentScopeUseCase` and `ConsentRepositoryPort` (`compareAndSet`), implemented by `ConsentScopeEnforcementService` with bounded O(1) striped `ReentrantLock` serialization (`64` stripes keyed by `consentId`) and fail-closed `ConsentScopeConcurrencyConflictException`.
- **I6 Technology Architecture (BDAT Technology View):** Java 25 LTS (`--release 25`), Spring Boot `4.2.1`, stateless OAuth2 + RFC 8705 mTLS resource-server protection in `ApiSecurityConfig` (`/open-banking/v3.1/aisp/consents/**`), RFC 9110 `If-Match` / `ETag` optimistic concurrency headers on `ConsentScopeEnforcementController`, and `ConcurrentHashMap.compute` atomic CAS in `InMemoryConsentRepository`.
- **I7 Governance & Rework:** Merged latest `origin/master` cleanly (`0` commits behind, zero conflicts, non-force push), remediated Gitleaks `generic-api-key` false positive in `ConsentScopeConcurrencyControllerTest` (`"ix-139-02"` + narrow historical `.gitleaksignore` fingerprint for commit `25f30e4` line 70), hardened `compareAndSet` null-consent fail-closed validation, added domain-specific BDD scenarios and I/O budget assertions, and verified all 6 Java modules, 4 frontend/MCP workspaces, Python validators, cumulative MVP-3 manifest, Gitleaks, and Trivy scans locally.
- **I8 Gherkin / SDD-BDD Specification:** Recorded in [`opf/opf_consent_scope_enforcement_followup_7.feature`](../../opf/opf_consent_scope_enforcement_followup_7.feature) (`5` executable scenarios backed by `Opf139ConsentScopeConcurrencyCucumberRunnerTest`, `Opf139ConsentScopeConcurrencyScenarioDriver`, and `Opf139ConsentScopeConcurrencyStepDefinitions`).

### Construction
- **C1 Spec-Driven Red-First TDD:**
  - **Initial RED -> GREEN (`25f30e4` -> `8bfbed0`):** Committed `opf/opf_consent_scope_enforcement_followup_7.feature`, Cucumber runner/driver, concurrency unit tests, and WebMvc tests prior to GREEN implementation.
  - **OPF-144 Rework RED -> GREEN:** Committed domain-specific concurrency, CAS conflict, CAS null-guard, and IO budget Gherkin/BDD/unit/WebMvc tests verified failing (RED) before committing fail-closed `compareAndSet(null, ...)` guards, historical `.gitleaksignore` remediation, and Gate B/Twelve-Factor documentation evidence (GREEN), with zero deleted, skipped, or weakened tests.
- **C2 Quality, Coverage & I/O Budget Gates:**
  - Bundle-wide and per-module JaCoCo coverage verified `>= 85%` (`>= 86%` in `identity-access/party-data-service`, `>= 90%` in `com.xbank.opf.party.infrastructure.config.security`), and every modified/added OPF-139 class verified `>= 95%` LINE and INSTRUCTION coverage.
  - Layer 1 scale/I/O budget gates verified in both unit (`ConsentScopeConcurrencyTest#enforcesBoundedIoBudgetAndZeroFilesystemScansOnRequestPaths`) and BDD (`@concurrency @io-budget`): bounded 64-stripe lock array, `<= 1` repository read per request (zero N+1 loops), bounded balance fetch (`<= 50`), `< 500 ms` burst latency, and zero filesystem scans (`Files.walk`, `Files.list`, `java.io.File`).

### Operations
- **O1 Rollout & Rollback:** Backward-compatible optional `If-Match` / `expectedVersion` and 7-arg constructors allow zero-downtime rollout and immediate rollback without schema incompatibility; `POST /open-banking/v3.1/aisp/consents/{consentId}/revoke` operates atomically inside the existing `/open-banking/v3.1/aisp/consents/**` security policy.
- **O2 Monitoring & Audit Verification:** Every granted, denied, conflict (`409`), and atomic revocation event emits `X-Audit-Chain-Hash` and appends to the tamper-evident SHA-256 chain inspectable via `GET /open-banking/v3.1/aisp/consents/{consentId}/audit-trail`.
- **O3 Change Governance & Gate B:** PR `#135` updated in place on branch `feat/opf_139-opf_consent_scope_enforcement_followup_7` targeting `master` with free self-hosted CI green; zero merge, self-approval, deploy, or service restart performed.

---

## 2. Twelve-Factor Compliance Table

| Factor | Status | Evidence |
|---|---|---|
| I. Codebase | PASS | Single `COPUR/OPF_Agentive_Platform_V4` codebase; zero environment-specific branches in consent concurrency code |
| II. Dependencies | PASS | Zero new Maven or npm dependencies introduced; Java 25 LTS & Spring Boot `4.2.1` enforced by `maven-enforcer-plugin` |
| III. Config | PASS | All service endpoints, ports, security issuer/audience, and persistence modes remain externalized via env placeholders in `application.yml` (`scripts/validate_service_capacity_12factor.py` PASS) |
| IV. Backing services | PASS | MongoDB (`ConsentDocument` / `MongoConsentRepositoryAdapter`) and OTLP remain externalized attached resources via `${MONGODB_URI}` and `${OTEL_EXPORTER_OTLP_ENDPOINT}` |
| V. Build, release, run | PASS | Immutable Maven JAR built via `mvn verify`; zero build/install steps at container startup |
| VI. Processes | PASS | Stateless Spring Security filter chain (`SessionCreationPolicy.STATELESS`); bounded 64-stripe in-process lock table holds zero session state |
| VII. Port binding | PASS | Binds `${SERVER_PORT:8081}` with `server.request.header.forwarded.strategy: framework` |
| VIII. Concurrency | PASS | Java 25 virtual threads (`spring.threads.virtual.enabled: true`), bounded 64-stripe `ReentrantLock` critical sections, and optimistic CAS `version` |
| IX. Disposability | PASS | Graceful shutdown (`30s`) and atomic CAS transitions prevent partial state writes on interruption |
| X. Dev/prod parity | PASS | Identical domain/application CAS concurrency contract across `InMemoryConsentRepository` and `ConsentDocument` / `MongoConsentRepositoryAdapter` |
| XI. Logs | PASS | Unbuffered structured console stdout logging with W3C `traceId`/`spanId`; zero `System.out`/`System.err` or local log files |
| XII. Admin processes | PASS | Consent audit inspection and atomic revocation execute through authenticated FAPI2 APIs with zero ad-hoc admin scripts |
