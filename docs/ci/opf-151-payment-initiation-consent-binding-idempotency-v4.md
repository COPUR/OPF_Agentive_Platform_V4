# OPF-151: Open Finance Payment Initiation Consent Binding & Replay Protection — Idempotency (Follow-Up 14)

- **Feature Card:** `OPF-151` (`UC-OPF-03` / `OPF-FS-03` / `OPF-F11`, TaskId `u3c2zfu36zliukiu1m0xsbbj`, Band `S3`)
- **Choreography Reference:** [`docs/system_architecture_v4.md`](../system_architecture_v4.md)
- **Gherkin Specification:** [`opf/opf_payment_initiation_consent_binding_followup_14.feature`](../../opf/opf_payment_initiation_consent_binding_followup_14.feature)
- **OpenAPI 3.1 Contract:** [`docs/api/opf-agentive-platform-v4-api-contract-v0.1.0-openapi-3.1.yaml`](../api/opf-agentive-platform-v4-api-contract-v0.1.0-openapi-3.1.yaml)
- **Functional Size (COSMIC / ISO 19761):** `9 CFP` (`2 E + 3 R + 2 W + 2 X`: `FP1` Payment consent binding verification `5 CFP`, `FP2` Consent replay rejection and audit `4 CFP`; separate squad estimate `5 SP`)

---

## 1. AIDLC & BDAT Phase Traceability

### Inception
- **I1 Intention:** Harden Open Finance PISP single-use payment initiation consent binding with a bounded, client-scoped idempotency ledger (`(clientId, Idempotency-Key)`), reservation token ownership, per-consent striped concurrency serialization, deterministic TTL expiry, strict token-consent binding on ledger inspection, and Layer 3 kill-switch protection inside the single-domain `identity-access/party-data-service` hexagonal boundary.
- **I2 Requirements & Vision:**
  - Safe network retries with identical `(clientId, Idempotency-Key)` and canonical SHA-256 payment payload fingerprint (`consentId|creditorAccount|canonicalAmount|currency`) return deterministic `200 OK` replays (`X-Idempotent-Replay: true`, `X-Idempotency-Key`, identical `paymentId`) with zero duplicate consent repository reads and zero duplicate payment bindings.
  - Reusing a payment `Idempotency-Key` with a mutated amount, currency, creditor account, or consent fails closed with HTTP `409 Conflict` (`IDEMPOTENCY_PAYLOAD_CONFLICT`, `IDEMPOTENCY_CONFLICT`, `retryable=false`) and zero state corruption.
  - Concurrent in-flight collisions fail closed with HTTP `409 Conflict` (`IDEMPOTENCY_IN_PROGRESS`, `CONCURRENCY_CONFLICT`, `retryable=true`), while rejected requests release reservations cleanly so keys are never poisoned.
  - Single-use consent replay with a fresh `Idempotency-Key` remains blocked fail-closed (`403 CONSENT_ALREADY_CONSUMED`, `REPLAY_VIOLATION`), and malformed keys fail closed (`403 INVALID_IDEMPOTENCY_KEY`).
  - Client-isolated lookup (`GET /open-banking/v3.1/pisp/consents/{consentId}/idempotency/{idempotencyKey}`) enforces mandatory `consent_id` token binding (`403 CONSENT_TOKEN_MISMATCH`), client isolation (`404 IDEMPOTENCY_RECORD_NOT_FOUND`), and W3C `traceparent` propagation on `200`/`403`/`404`/`503`.
- **I3 Business Architecture (BDAT Business View):** Supports regulated Open Finance PISP retry safety and single-use consent replay protection (`UC-OPF-03` / `OPF-FS-03` / `OPF-F11`) under BIAN single-domain ownership and idempotency rules.
- **I4 Data Architecture (BDAT Data View):** Pure Java 25 immutable domain models (`PaymentIdempotencyRecord`, `PaymentIdempotencyDisabledException`, `PaymentIdempotencyRecordNotFoundException`, updated `PaymentBindingFailureCategory`) enforce safe ASCII key hygiene (`^[A-Za-z0-9._:-]{1,128}$`), positive amount, non-negative replay counter, and strict TTL expiry (`now >= expiresAt`).
- **I5 Application Architecture (BDAT Application View):** Extended `BindPaymentInitiationConsentUseCase` and `PaymentInitiationConsentBindingService` backward-compatibly with `PaymentIdempotencyPort` (`tryReserve` -> `commit` / `releaseReservation` / `recordReplay` / `find`), `PaymentIdempotencyPort.noop()` for legacy callers, 64-stripe per-consent lock serialization (`stripeLock -> idempotencyPort -> bindingPort`), and Layer 3 kill switch (`opf.payment-binding-idempotency.enabled`).
- **I6 Technology Architecture (BDAT Technology View):** Java 25 LTS (`--release 25`), Spring Boot `4.2.1`, stateless OAuth2 + RFC 8705 mTLS resource-server protection in `ApiSecurityConfig` (`/open-banking/v3.1/pisp/consents/**`), thread-safe O(1) access-order LRU `InMemoryPaymentIdempotencyAdapter` enforcing reservation-token ownership on `commit(...)`, enriched `PaymentInitiationBindingController`, and validated Twelve-Factor `opf.payment-binding-idempotency.*` properties in `PartyModuleProperties`, `PartyCapacityConfig`, and `application.yml`.
- **I7 Governance & Scale Testing:** Layer 1 per-PR I/O budget assertions (`PaymentConsentBindingIdempotencyTest` and `@idempotency @io-budget`), Layer 3 kill switch (`opf.payment-binding-idempotency.enabled=false` -> HTTP `503 PAYMENT_IDEMPOTENCY_DISABLED` with `traceparent`), validated Twelve-Factor config bounds, and OpenAPI 3.1 contract verification.
- **I8 Gherkin / SDD-BDD Specification:** Recorded in [`opf/opf_payment_initiation_consent_binding_followup_14.feature`](../../opf/opf_payment_initiation_consent_binding_followup_14.feature) (`6` executable scenarios backed by `Opf151PaymentConsentIdempotencyCucumberRunnerTest`, `Opf151PaymentConsentIdempotencyScenarioDriver`, and `Opf151PaymentConsentIdempotencyStepDefinitions`).

### Construction
- **C1 Spec-Driven Red-First TDD:**
  - **RED:** Committed [`opf/opf_payment_initiation_consent_binding_followup_14.feature`](../../opf/opf_payment_initiation_consent_binding_followup_14.feature), Cucumber runner/driver/steps, `PaymentConsentBindingIdempotencyTest`, and `PaymentConsentBindingIdempotencyControllerTest` prior to production implementation and verified expected RED compile failure on missing OPF-151 symbols.
  - **GREEN:** Implemented pure domain idempotency models/exceptions/taxonomy, outbound `PaymentIdempotencyPort`, reservation-owned bounded LRU `InMemoryPaymentIdempotencyAdapter`, backward-compatible `BindPaymentInitiationConsentUseCase` and `PaymentInitiationConsentBindingService`, enriched `PaymentInitiationBindingController`, Twelve-Factor `PartyModuleProperties` / `PartyCapacityConfig` / `application.yml`, and OpenAPI 3.1 contract updates with zero deleted, skipped, or weakened tests.
- **C2 Quality, Coverage & I/O Budget Gates:**
  - Bundle-wide and per-module JaCoCo coverage verified `>= 85%` (`>= 86%` in `identity-access/party-data-service`), and every added/modified OPF-151 class verified `>= 85%` LINE and INSTRUCTION coverage.
  - Layer 1 I/O budget gates verified in both unit and BDD suites: bounded LRU capacity (`<= max-entries`), O(1) lookup/eviction, zero duplicate consent repository reads on replay, `<= 1` repository read per request, `< 500 ms` burst latency, and zero filesystem scans (`Files.walk`, `Files.list`, `java.io.File`).

### Operations
- **O1 Rollout & Rollback:** Additive `X-Idempotency-Key` response header, additive inspection endpoint, and `opf.payment-binding-idempotency.enabled` (`OPF_PAYMENT_IDEMPOTENCY_ENABLED`) kill switch enable staged rollout (`1% -> 10% -> 100%`) and instant rollback.
- **O2 Endpoints & Contracts:**
  - `POST /open-banking/v3.1/pisp/consents/{consentId}/payments` — requires safe ASCII `Idempotency-Key`, returns `201 Created` on fresh bind or `200 OK` (`X-Idempotent-Replay: true`, `X-Idempotency-Key`) on replay, `409 Conflict` on payload/in-progress conflict, `403 Forbidden` on replay/scope/key violations, `503 Service Unavailable` when kill switch disabled.
  - `GET /open-banking/v3.1/pisp/consents/{consentId}/idempotency/{idempotencyKey}` — client-isolated and consent-bound ledger inspection (`200 OK`, `403 CONSENT_TOKEN_MISMATCH`, `404 IDEMPOTENCY_RECORD_NOT_FOUND`, `503 PAYMENT_IDEMPOTENCY_DISABLED`).
- **O3 Change Governance:** PR targeting `master` from `feat/opf_151-opf_payment_initiation_consent_binding_followup_14` with free self-hosted CI; zero merge, self-approval, deploy, or service restart performed.

---

## 2. Twelve-Factor Compliance Table

| Factor | Status | Evidence |
|---|---|---|
| I. Codebase | PASS | Single `COPUR/OPF_Agentive_Platform_V4` codebase; zero environment-specific branches |
| II. Dependencies | PASS | Zero new Maven or npm dependencies introduced; Java 25 LTS & Spring Boot `4.2.1` enforced by `maven-enforcer-plugin` |
| III. Config | PASS | `opf.payment-binding-idempotency.*` externalized via env placeholders in `application.yml` and validated by `@Validated PartyModuleProperties` (`scripts/validate_service_capacity_12factor.py` PASS) |
| IV. Backing services | PASS | MongoDB (`${MONGODB_URI}`) and OTLP (`${OTEL_EXPORTER_OTLP_ENDPOINT}`) remain externalized attached resources behind hexagonal ports |
| V. Build, release, run | PASS | Immutable Maven JAR built via `mvn verify`; zero build/install steps at container startup |
| VI. Processes | PASS | Stateless Spring Security filter chain (`SessionCreationPolicy.STATELESS`); bounded LRU store abstracted behind `PaymentIdempotencyPort` |
| VII. Port binding | PASS | Binds `${SERVER_PORT:8081}` with `server.request.header.forwarded.strategy: framework` |
| VIII. Concurrency | PASS | Java 25 virtual threads (`spring.threads.virtual.enabled: true`), bounded 64-stripe per-consent locks, deadlock-free `tryReserve`/`commit`/`releaseReservation` protocol |
| IX. Disposability | PASS | Graceful shutdown (`30s`), `finally`-guarded reservation release on error, and TTL-bounded records prevent stuck keys or partial writes |
| X. Dev/prod parity | PASS | Identical domain/application idempotency contract, SHA-256 fingerprinting, and failure taxonomy across local and production profiles |
| XI. Logs | PASS | Unbuffered structured SLF4J stdout console logging with W3C `traceId`/`spanId` and redacted correlation fields; zero `System.out`/`System.err` or local log files |
| XII. Admin processes | PASS | Client-isolated and consent-bound idempotency inspection and audit verification execute through authenticated FAPI2 endpoints with kill-switch protection |
