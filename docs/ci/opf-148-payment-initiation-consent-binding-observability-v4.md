# OPF-148: Open Finance Payment Initiation Consent Binding & Replay Protection — Observability (Follow-Up 12)

- **Feature Card:** `OPF-148` (`UC-OPF-03` / `OPF-FS-03` / `OPF-F11`, TaskId `znn1puv23f85061b37857b16`, Band `S3`)
- **Choreography Reference:** [`docs/system_architecture_v4.md`](../system_architecture_v4.md)
- **Gherkin Specification:** [`opf/opf_payment_initiation_consent_binding_followup_12.feature`](../../opf/opf_payment_initiation_consent_binding_followup_12.feature)
- **OpenAPI 3.1 Contract:** [`docs/api/opf-agentive-platform-v4-api-contract-v0.1.0-openapi-3.1.yaml`](../api/opf-agentive-platform-v4-api-contract-v0.1.0-openapi-3.1.yaml)
- **Functional Size (COSMIC / ISO 19761):** `9 CFP` (`2 E + 3 R + 2 W + 2 X`: `FP1` Payment consent binding verification `5 CFP`, `FP2` Consent replay rejection and audit `4 CFP`; separate squad estimate `5 SP`)
- **Debt Clearance:**
  - `DEBT-OPF-27E0A257` & `DEBT-OPF-E43C7690`: Replaced boilerplate repo/PR Gherkin with executable domain-specific observability, classified failure diagnostics, W3C `traceparent` correlation, PII/token redaction, telemetry sink failure isolation, and I/O budget scenarios in [`opf/opf_payment_initiation_consent_binding_followup_12.feature`](../../opf/opf_payment_initiation_consent_binding_followup_12.feature) backed by real Cucumber JVM step definitions (`Opf148PaymentConsentObservabilityStepDefinitions` and `Opf148PaymentConsentObservabilityScenarioDriver`).
  - `DEBT-OPF-BAA98FBB`: Enforced explicit Layer 1 I/O budget gates (bounded recent-failure ring buffer configured via `opf.payment-binding-observability.max-recent-failures`, fixed 1024-sample circular latency window, `<= 1` consent repository read per request with zero N+1 loops, `< 500 ms` burst latency, and static verification of zero `Files.walk` / `Files.list` / `java.io.File` filesystem scans on request paths).

---

## 1. AIDLC & BDAT Phase Traceability

### Inception
- **I1 Intention:** Make Open Finance PISP single-use payment initiation consent binding, client-scoped idempotency resolution, payload conflict detection, and single-use consent replay protection operationally observable with classified failures, W3C Trace Context correlation, bounded diagnostics, and fail-safe telemetry sink isolation inside the single-domain `identity-access/party-data-service` hexagonal boundary.
- **I2 Requirements & Vision:** Every bound payment (`201`), idempotent replay (`200`), payload conflict (`409`), single-use replay rejection (`403`), token mismatch (`403`), and consent-state failure (`403`) must emit redacted structured telemetry carrying deterministic failure taxonomy (`PaymentBindingFailureCategory`), retryability, W3C `traceparent` / `traceId`, microsecond latency, and SHA-256 `auditHash`. Telemetry sink outages must never bypass fail-closed payment consent binding or replay protection and must surface `DEGRADED` operational health; audit chain tampering must surface `CRITICAL` health immediately.
- **I3 Business Architecture (BDAT Business View):** Supports regulated Open Finance PISP operational monitoring, replay-attack detection, and incident triage (`UC-OPF-03` / `OPF-FS-03` / `OPF-F11`) without exposing customer IBANs, payment amounts, Bearer tokens, or DPoP proofs in telemetry.
- **I4 Data Architecture (BDAT Data View):** Pure Java 25 immutable domain records (`PaymentBindingFailureCategory`, `PaymentBindingTelemetryEvent`, `PaymentBindingObservabilitySnapshot`) omit `creditorAccount` and raw monetary amounts from telemetry payloads and redact `Bearer`, `DPoP`, `eyJ*` JWT prefixes, `token=`/`secret=`/`password=` substrings, and oversized correlation strings before storage or structured logging.
- **I5 Application Architecture (BDAT Application View):** Extended `BindPaymentInitiationConsentUseCase` and `PaymentInitiationConsentBindingService` backward-compatibly with W3C `traceparent` propagation (excluded from canonical `payloadFingerprint()` so idempotent retries across spans match deterministically), `PaymentBindingObservabilityPort`, fail-safe sink failure isolation (`AtomicLong sinkFailureCount`), Layer 3 kill-switch guard (`PaymentBindingObservabilityDisabledException`), and bounded per-consent failure queries (`getRecentFailures`).
- **I6 Technology Architecture (BDAT Technology View):** Java 25 LTS (`--release 25`), Spring Boot `4.2.1`, stateless OAuth2 + RFC 8705 mTLS resource-server protection in `ApiSecurityConfig` (`/open-banking/v3.1/pisp/**`), `InMemoryPaymentBindingObservabilityAdapter` with fixed 1024-sample circular latency window and bounded `ArrayDeque` failure ring buffer, structured SLF4J stdout logging, and updated OTel collector PII redaction (`x-jws-signature`) and Grafana panel 5 for PISP `403`/`409` replay and conflict telemetry.
- **I7 Governance & Scale Testing:** Layer 1 per-PR I/O budget assertions (`PaymentConsentBindingObservabilityTest` and `@observability @io-budget`), Layer 3 kill switch (`opf.payment-binding-observability.enabled` -> HTTP `503 PAYMENT_OBSERVABILITY_DISABLED`), validated Twelve-Factor config bounds in `PartyModuleProperties`, and OpenAPI 3.1 contract updates validated in CI.
- **I8 Gherkin / SDD-BDD Specification:** Recorded in [`opf/opf_payment_initiation_consent_binding_followup_12.feature`](../../opf/opf_payment_initiation_consent_binding_followup_12.feature) (`6` executable scenarios backed by `Opf148PaymentConsentObservabilityCucumberRunnerTest`, `Opf148PaymentConsentObservabilityScenarioDriver`, and `Opf148PaymentConsentObservabilityStepDefinitions`).

### Construction
- **C1 Spec-Driven Red-First TDD:**
  - **RED:** Committed [`opf/opf_payment_initiation_consent_binding_followup_12.feature`](../../opf/opf_payment_initiation_consent_binding_followup_12.feature), Cucumber runner/driver/steps, `PaymentConsentBindingObservabilityTest`, and `PaymentConsentBindingObservabilityControllerTest` prior to production implementation and verified compile failure on missing OPF-148 symbols.
  - **GREEN:** Implemented pure domain taxonomy/redaction/snapshot models, outbound `PaymentBindingObservabilityPort`, fail-safe `PaymentInitiationConsentBindingService` instrumentation, bounded `InMemoryPaymentBindingObservabilityAdapter`, enriched `PaymentInitiationBindingController` endpoints and observable error headers, Twelve-Factor `PartyModuleProperties` / `application.yml` configuration, OTel/Grafana observability pack updates, and OpenAPI 3.1 contract entries with zero deleted, skipped, or weakened tests.
- **C2 Quality, Coverage & I/O Budget Gates:**
  - Bundle-wide and per-module JaCoCo coverage verified `>= 85%` (`>= 86%` in `identity-access/party-data-service`, `>= 90%` in `com.xbank.opf.party.infrastructure.config.security`), and every added/modified OPF-148 class verified `>= 95%` LINE and INSTRUCTION coverage.
  - Layer 1 I/O budget gates verified in both unit and BDD suites: bounded ring buffer (`<= maxRecentFailures`), fixed 1024-sample latency window, `<= 1` consent repository read per request (zero N+1 loops), `< 500 ms` burst latency, and zero filesystem scans (`Files.walk`, `Files.list`, `java.io.File`).

### Operations
- **O1 Rollout & Rollback:** Backward-compatible optional `traceparent` header, backward-compatible enriched JSON error fields, and `opf.payment-binding-observability.enabled` (`OPF_PAYMENT_OBS_ENABLED`) kill switch enable staged rollout (`1% -> 10% -> 100%`) and instant rollback without breaking existing PISP callers.
- **O2 Monitoring & Operational Diagnostics:**
  - `GET /open-banking/v3.1/pisp/consents/diagnostics` returns `PaymentBindingObservabilitySnapshot` (`healthStatus`, `auditChainVerified`, counters including `idempotentReplayCount`, `replayViolationCount`, and `conflictCount`, `denialRate`, `p95LatencyMicros`, `maxLatencyMicros`, `telemetrySinkFailures`, `reasonCodeCounts`, `failureCategoryCounts`, bounded `recentFailures`) plus `X-Observability-Health`, `X-FAPI-Interaction-ID`, and `traceparent`.
  - `GET /open-banking/v3.1/pisp/consents/{consentId}/diagnostics/failures?limit=20` returns bounded redacted per-consent failure telemetry (enforcing `1 <= limit <= maxRecentFailures`).
  - All payment binding error responses emit `traceparent`, `X-Payment-Failure-Category`, `X-Payment-Retryable`, and `X-Audit-Chain-Hash` headers alongside structured error fields (`failureCategory`, `retryable`, `traceId`, `traceparent`).
- **O3 Change Governance:** PR opened from `feat/opf_148-opf_payment_initiation_consent_binding_followup_12` targeting `master` with free self-hosted CI; zero merge, self-approval, deploy, or service restart performed.

---

## 2. Twelve-Factor Compliance Table

| Factor | Status | Evidence |
|---|---|---|
| I. Codebase | PASS | Single `COPUR/OPF_Agentive_Platform_V4` codebase; zero environment-specific branches in payment binding observability code |
| II. Dependencies | PASS | Zero new Maven or npm dependencies introduced; Java 25 LTS & Spring Boot `4.2.1` enforced by `maven-enforcer-plugin` |
| III. Config | PASS | `opf.payment-binding-observability.*` externalized via env placeholders in `application.yml` and validated by `@Validated PartyModuleProperties` (`scripts/validate_service_capacity_12factor.py` PASS) |
| IV. Backing services | PASS | MongoDB (`${MONGODB_URI}`) and OTLP (`${OTEL_EXPORTER_OTLP_ENDPOINT}`) remain externalized attached resources; telemetry sink errors isolated fail-safe |
| V. Build, release, run | PASS | Immutable Maven JAR built via `mvn verify`; zero build/install steps at container startup |
| VI. Processes | PASS | Stateless Spring Security filter chain (`SessionCreationPolicy.STATELESS`); bounded in-process observability ring buffers hold zero session state |
| VII. Port binding | PASS | Binds `${SERVER_PORT:8081}` with `server.request.header.forwarded.strategy: framework` |
| VIII. Concurrency | PASS | Java 25 virtual threads (`spring.threads.virtual.enabled: true`), atomic single-use consent binding adapter, synchronized bounded observability adapter |
| IX. Disposability | PASS | Graceful shutdown (`30s`) and fail-safe telemetry sink isolation prevent dropped replay-protection guarantees on interruption |
| X. Dev/prod parity | PASS | Identical domain/application observability contract and W3C `traceparent` / OTel collector PII redaction across local and production profiles |
| XI. Logs | PASS | Unbuffered structured SLF4J stdout console logging with W3C `traceId`/`spanId` and redacted correlation fields (zero IBAN/credential leakage); zero `System.out`/`System.err` or local log files |
| XII. Admin processes | PASS | Operational diagnostics and per-consent failure inspection execute through authenticated FAPI2 PISP endpoints with bounded query limits and kill-switch protection |
