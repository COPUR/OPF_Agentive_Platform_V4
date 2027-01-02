# OPF-149: Open Finance Consent Scope Validation & Fail-Closed Token Enforcement — Idempotency (Follow-Up 13)

- **Feature Card:** `OPF-149` (`UC-OPF-03` / `OPF-FS-03` / `OPF-F11`, TaskId `c9t27f26wv57n5rbl4qd07f0`, Band `S3`)
- **Choreography Reference:** [`docs/system_architecture_v4.md`](../system_architecture_v4.md)
- **Gherkin Specification:** [`opf/opf_consent_scope_enforcement_followup_13.feature`](../../opf/opf_consent_scope_enforcement_followup_13.feature)
- **OpenAPI 3.1 Contract:** [`docs/api/opf-agentive-platform-v4-api-contract-v0.1.0-openapi-3.1.yaml`](../api/opf-agentive-platform-v4-api-contract-v0.1.0-openapi-3.1.yaml)
- **Functional Size (COSMIC / ISO 19761):** `9 CFP` (`2 E + 3 R + 2 W + 2 X`: `FP1` Consent scope authorization check `5 CFP`, `FP2` Out-of-scope rejection and audit `4 CFP`; separate squad estimate `3 SP`)
- **Debt Clearance:**
  - `DEBT-OPF-27E0A257` & `DEBT-OPF-E43C7690`: Replaced boilerplate repo/PR Gherkin with executable domain-specific idempotent replay, canonical SHA-256 payload conflict detection, cross-client isolation, fail-closed post-revocation checks, TTL expiry, and Layer 1 I/O budget scenarios in [`opf/opf_consent_scope_enforcement_followup_13.feature`](../../opf/opf_consent_scope_enforcement_followup_13.feature), backed by real Cucumber JVM step definitions (`Opf149ConsentScopeIdempotencyStepDefinitions` and `Opf149ConsentScopeIdempotencyScenarioDriver`).
  - `DEBT-OPF-BAA98FBB`: Enforced explicit Layer 1 I/O budget gates (bounded O(1) access-order LRU idempotency ledger configured via `opf.consent-idempotency.max-entries`, deterministic TTL expiry via `opf.consent-idempotency.ttl-seconds`, zero duplicate balance fetches on replay, `<= 1` repository read per request with zero N+1 loops, `< 500 ms` burst latency, and static verification of zero `Files.walk` / `Files.list` / `java.io.File` filesystem scans on request paths).

---

## 1. AIDLC & BDAT Phase Traceability

### Inception
- **I1 Intention:** Make Open Finance consent scope validation, balance retrieval enforcement, and atomic consent revocation deterministically idempotent per authenticated client (`(clientId, Idempotency-Key)`) inside the single-domain `identity-access/party-data-service` hexagonal boundary while preserving fail-closed token enforcement, SHA-256 audit hash chaining, and operational observability.
- **I2 Requirements & Vision:**
  - Safe network retries with identical `(clientId, Idempotency-Key)` and matching canonical SHA-256 request fingerprint (`operation|consentId|canonicalSortedScopes|accountId|expectedVersion`) return deterministic replays (`X-Idempotent-Replay: true`, `originalAuditId`) without duplicating balance reads or repeating atomic revocation CAS mutations.
  - Reusing an `Idempotency-Key` with a different scope, account, consent, version, or operation fails closed with HTTP `409 Conflict` (`IDEMPOTENCY_PAYLOAD_CONFLICT`, `IDEMPOTENCY_CONFLICT`, `retryable=false`) and zero state corruption.
  - Concurrent in-flight collisions fail closed with HTTP `409 Conflict` (`IDEMPOTENCY_IN_PROGRESS`, `CONCURRENCY_CONFLICT`, `retryable=true`), while failed/rejected requests release reservations cleanly so keys are never poisoned.
  - Token preconditions (`TOKEN_UNAUTHENTICATED`, `TOKEN_NOT_CLIENT_BOUND`, `TOKEN_EXPIRED`, `TOKEN_CONSENT_MISMATCH`) and live post-revocation / expiry checks on scope and balance replays always fail closed (`403 CONSENT_REVOKED` / `CONSENT_EXPIRED`) so revocation takes effect immediately even against previously committed idempotency keys.
  - Cross-client access is strictly isolated by `(clientId, idempotencyKey)` with `404 IDEMPOTENCY_RECORD_NOT_FOUND` on foreign lookups.
- **I3 Business Architecture (BDAT Business View):** Supports regulated Open Finance AISP/PISP retry safety (`UC-OPF-03` / `OPF-FS-03` / `OPF-F11`) across the Party/Consent Service Domain (`EnforceConsentScopeUseCase`) under BIAN single-domain ownership and idempotency rules.
- **I4 Data Architecture (BDAT Data View):** Pure Java 25 immutable domain models (`ConsentScopeIdempotencyRecord`, `ConsentScopeIdempotencyConflictException`, `ConsentIdempotencyDisabledException`, `ConsentIdempotencyRecordNotFoundException`) and updated `ConsentEnforcementFailureCategory` (`IDEMPOTENCY_CONFLICT(409, false)`) validate ASCII key hygiene (`^[A-Za-z0-9._:-]{1,128}$`), normalize multi-scope ordering in SHA-256 payload fingerprints, and enforce strict expiry boundaries (`now >= expiresAt`).
- **I5 Application Architecture (BDAT Application View):** Extended `EnforceConsentScopeUseCase` and `ConsentScopeEnforcementService` backward-compatibly with `ConsentScopeIdempotencyPort` (`tryReserve` -> `commit` / `releaseReservation` / `recordReplay` / `find`), deterministic `ConsentScopeIdempotencyPort.noop()` for legacy callers, per-consent striped lock serialization (`stripeLock -> idempotencyPort` deadlock-free lock order), Layer 3 kill-switch guard (`opf.consent-idempotency.enabled`), and optional strict revocation key requirement (`opf.consent-idempotency.require-key-for-revocation`).
- **I6 Technology Architecture (BDAT Technology View):** Java 25 LTS (`--release 25`), Spring Boot `4.2.1`, stateless OAuth2 + RFC 8705 mTLS resource-server protection in `ApiSecurityConfig` (`/open-banking/v3.1/aisp/consents/**`), thread-safe O(1) access-order LRU `InMemoryConsentScopeIdempotencyAdapter`, enriched `ConsentScopeEnforcementController` (`Idempotency-Key`, `X-Idempotent-Replay`, `X-Idempotency-Key`, `GET /{consentId}/idempotency/{idempotencyKey}`), and validated Twelve-Factor `opf.consent-idempotency.*` properties in `PartyModuleProperties` and `application.yml`.
- **I7 Governance & Scale Testing:** Layer 1 per-PR I/O budget assertions (`ConsentScopeIdempotencyTest` and `@idempotency @io-budget`), Layer 3 kill switch (`opf.consent-idempotency.enabled=false` -> HTTP `503 CONSENT_IDEMPOTENCY_DISABLED` on keyed requests/lookups while non-keyed callers continue unaffected), validated Twelve-Factor config bounds, and OpenAPI 3.1 contract verification.
- **I8 Gherkin / SDD-BDD Specification:** Recorded in [`opf/opf_consent_scope_enforcement_followup_13.feature`](../../opf/opf_consent_scope_enforcement_followup_13.feature) (`6` executable scenarios backed by `Opf149ConsentScopeIdempotencyCucumberRunnerTest`, `Opf149ConsentScopeIdempotencyScenarioDriver`, and `Opf149ConsentScopeIdempotencyStepDefinitions`).

### Construction
- **C1 Spec-Driven Red-First TDD:**
  - **RED:** Committed [`opf/opf_consent_scope_enforcement_followup_13.feature`](../../opf/opf_consent_scope_enforcement_followup_13.feature), Cucumber runner/driver/steps, `ConsentScopeIdempotencyTest`, and `ConsentScopeIdempotencyControllerTest` prior to production implementation and verified expected RED compile failure on missing OPF-149 symbols.
  - **GREEN:** Implemented pure domain idempotency models/exceptions/taxonomy, outbound `ConsentScopeIdempotencyPort`, bounded LRU `InMemoryConsentScopeIdempotencyAdapter`, backward-compatible `EnforceConsentScopeUseCase` and `ConsentScopeEnforcementService` idempotency flow, enriched `ConsentScopeEnforcementController`, Twelve-Factor `PartyModuleProperties` / `PartyCapacityConfig` / `application.yml`, and OpenAPI 3.1 contract updates with zero deleted, skipped, or weakened tests.
- **C2 Quality, Coverage & I/O Budget Gates:**
  - Bundle-wide and per-module JaCoCo coverage verified `>= 85%` (`>= 86%` in `identity-access/party-data-service`, `>= 90%` in `com.xbank.opf.party.infrastructure.config.security`), and every added/modified OPF-149 class verified high LINE and INSTRUCTION coverage.
  - Layer 1 I/O budget gates verified in both unit and BDD suites: bounded LRU capacity (`<= max-entries`), O(1) lookup/eviction, zero duplicate balance reads on replay, `<= 1` repository read per request, `< 500 ms` burst latency, and zero filesystem scans (`Files.walk`, `Files.list`, `java.io.File`).

### Operations
- **O1 Rollout & Rollback:** Optional `Idempotency-Key` header, additive response headers/fields (`X-Idempotent-Replay`, `X-Idempotency-Key`, `idempotentReplay`, `originalAuditId`), and `opf.consent-idempotency.enabled` (`OPF_CONSENT_IDEMPOTENCY_ENABLED`) kill switch enable staged rollout (`1% -> 10% -> 100%`) and instant rollback without breaking existing AISP callers.
- **O2 Endpoints & Contracts:**
  - `GET /open-banking/v3.1/aisp/consents/{consentId}/accounts/{accountId}/balances` — optional `Idempotency-Key`, returns `X-Idempotent-Replay`, `X-Idempotency-Key`, cached balances on safe replay (fail-closed if consent revoked/expired).
  - `POST /open-banking/v3.1/aisp/consents/{consentId}/enforce` — optional `Idempotency-Key`, canonical multi-scope SHA-256 fingerprint, `409 IDEMPOTENCY_PAYLOAD_CONFLICT` on mismatched reuse.
  - `POST /open-banking/v3.1/aisp/consents/{consentId}/revoke` — optional (or config-required) `Idempotency-Key`, safe concurrent/sequential replay of atomic revocation at original version without repeating CAS mutation.
  - `GET /open-banking/v3.1/aisp/consents/{consentId}/idempotency/{idempotencyKey}` — client-isolated and consent-scoped ledger inspection (`200 OK`, `404 IDEMPOTENCY_RECORD_NOT_FOUND`, `503 CONSENT_IDEMPOTENCY_DISABLED`).
- **O3 Change Governance:** PR opened from `feat/opf_149-opf_consent_scope_enforcement_followup_13` targeting `master` with free self-hosted CI; zero merge, self-approval, deploy, or service restart performed.

---

## 2. Twelve-Factor Compliance Table

| Factor | Status | Evidence |
|---|---|---|
| I. Codebase | PASS | Single `COPUR/OPF_Agentive_Platform_V4` codebase; zero environment-specific branches in consent idempotency code |
| II. Dependencies | PASS | Zero new Maven or npm dependencies introduced; Java 25 LTS & Spring Boot `4.2.1` enforced by `maven-enforcer-plugin` |
| III. Config | PASS | `opf.consent-idempotency.*` externalized via env placeholders in `application.yml` and validated by `@Validated PartyModuleProperties` (`scripts/validate_service_capacity_12factor.py` PASS) |
| IV. Backing services | PASS | MongoDB (`${MONGODB_URI}`) and OTLP (`${OTEL_EXPORTER_OTLP_ENDPOINT}`) remain externalized attached resources behind hexagonal ports |
| V. Build, release, run | PASS | Immutable Maven JAR built via `mvn verify`; zero build/install steps at container startup |
| VI. Processes | PASS | Stateless Spring Security filter chain (`SessionCreationPolicy.STATELESS`); bounded LRU store abstracted behind `ConsentScopeIdempotencyPort` |
| VII. Port binding | PASS | Binds `${SERVER_PORT:8081}` with `server.request.header.forwarded.strategy: framework` |
| VIII. Concurrency | PASS | Java 25 virtual threads (`spring.threads.virtual.enabled: true`), bounded 64-stripe per-consent locks, deadlock-free `tryReserve`/`commit`/`releaseReservation` protocol |
| IX. Disposability | PASS | Graceful shutdown (`30s`), `finally`-guarded reservation release on error, and TTL-bounded records prevent stuck keys or partial writes |
| X. Dev/prod parity | PASS | Identical domain/application idempotency contract, SHA-256 fingerprinting, and failure taxonomy across local and production profiles |
| XI. Logs | PASS | Unbuffered structured SLF4J stdout console logging with W3C `traceId`/`spanId` and redacted correlation fields; zero `System.out`/`System.err` or local log files |
| XII. Admin processes | PASS | Client-isolated idempotency inspection and audit verification execute through authenticated FAPI2 endpoints with kill-switch protection |
