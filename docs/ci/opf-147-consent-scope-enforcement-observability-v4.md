# OPF-147: Open Finance Consent Scope Validation & Fail-Closed Token Enforcement — Observability (Follow-Up 11)

- **Feature Card:** `OPF-147` (`UC-OPF-03` / `OPF-FS-03` / `OPF-F11`, TaskId `gdoh2fgh58vj258est2lvhkq`, Band `S3`)
- **Choreography Reference:** [`docs/system_architecture_v4.md`](../system_architecture_v4.md)
- **Gherkin Specification:** [`opf/opf_consent_scope_enforcement_followup_11.feature`](../../opf/opf_consent_scope_enforcement_followup_11.feature)
- **OpenAPI 3.1 Contract:** [`docs/api/opf-agentive-platform-v4-api-contract-v0.1.0-openapi-3.1.yaml`](../api/opf-agentive-platform-v4-api-contract-v0.1.0-openapi-3.1.yaml)
- **Functional Size (COSMIC / ISO 19761):** `9 CFP` (`2 E + 3 R + 2 W + 2 X`: `FP1` Consent scope authorization check `5 CFP`, `FP2` Out-of-scope rejection and audit `4 CFP`; separate squad estimate `3 SP`)
- **Debt Clearance:**
  - `DEBT-OPF-27E0A257` & `DEBT-OPF-E43C7690`: Replaced boilerplate repo/PR Gherkin with executable domain-specific observability, classified failure diagnostics, W3C `traceparent` correlation, PII/token redaction, telemetry sink failure isolation, and I/O budget scenarios in [`opf/opf_consent_scope_enforcement_followup_11.feature`](../../opf/opf_consent_scope_enforcement_followup_11.feature) backed by real Cucumber JVM step definitions (`Opf147ConsentScopeObservabilityStepDefinitions` and `Opf147ConsentScopeObservabilityScenarioDriver`).
  - `DEBT-OPF-BAA98FBB`: Enforced explicit Layer 1 I/O budget gates (bounded recent-failure ring buffer configured via `opf.consent-observability.max-recent-failures`, fixed 1024-sample circular latency window, `<= 1` repository read per request with zero N+1 loops, `< 500 ms` burst latency, and static verification of zero `Files.walk` / `Files.list` / `java.io.File` filesystem scans on request paths).

---

## 1. AIDLC & BDAT Phase Traceability

### Inception
- **I1 Intention:** Make Open Finance consent scope validation, fail-closed token enforcement, optimistic CAS conflict handling, and atomic revocation operationally observable with classified failures, W3C Trace Context correlation, bounded diagnostics, and fail-safe telemetry sink isolation inside the single-domain `identity-access/party-data-service` hexagonal boundary.
- **I2 Requirements & Vision:** Every granted, denied (`403`), conflict (`409`), missing-account (`404`), and atomic revocation event must emit redacted structured telemetry carrying deterministic failure taxonomy (`ConsentEnforcementFailureCategory`), retryability, W3C `traceparent` / `traceId`, microsecond latency, and SHA-256 `auditHash`. Telemetry sink outages must never bypass fail-closed consent enforcement and must surface `DEGRADED` operational health; audit chain tampering must surface `CRITICAL` health immediately.
- **I3 Business Architecture (BDAT Business View):** Supports regulated Open Finance AISP/PISP operational monitoring and incident triage (`UC-OPF-03` / `OPF-FS-03` / `OPF-F11`) without exposing customer PII, Bearer tokens, or DPoP proofs.
- **I4 Data Architecture (BDAT Data View):** Pure Java 25 immutable domain records (`ConsentEnforcementFailureCategory`, `ConsentScopeTelemetryEvent`, `ConsentObservabilitySnapshot`) redact `Bearer`, `DPoP`, `eyJ*` JWT prefixes, `token=`/`secret=` substrings, and oversized correlation strings before storage or structured logging.
- **I5 Application Architecture (BDAT Application View):** Extended `EnforceConsentScopeUseCase` and `ConsentScopeEnforcementService` backward-compatibly with W3C `traceparent` propagation, `ConsentScopeObservabilityPort`, fail-safe sink failure isolation (`AtomicLong sinkFailureCount`), Layer 3 kill-switch guard (`ConsentObservabilityDisabledException`), and bounded per-consent failure queries (`getRecentFailures`).
- **I6 Technology Architecture (BDAT Technology View):** Java 25 LTS (`--release 25`), Spring Boot `4.2.1`, stateless OAuth2 + RFC 8705 mTLS resource-server protection in `ApiSecurityConfig` (`/open-banking/v3.1/aisp/consents/**`), `InMemoryConsentScopeObservabilityAdapter` with fixed 1024-sample circular latency window and bounded `ArrayDeque` failure ring buffer, structured SLF4J stdout logging, and updated OTel collector PII redaction (`x-client-cert`, `cookie`) and Grafana panel 4 for consent `403`/`409` telemetry.
- **I7 Governance & Scale Testing:** Layer 1 per-PR I/O budget assertions (`ConsentScopeObservabilityTest` and `@observability @io-budget`), Layer 3 kill switch (`opf.consent-observability.enabled` -> HTTP `503 CONSENT_OBSERVABILITY_DISABLED`), validated Twelve-Factor config bounds in `PartyModuleProperties`, and OpenAPI 3.1 contract updates validated in CI.
- **I8 Gherkin / SDD-BDD Specification:** Recorded in [`opf/opf_consent_scope_enforcement_followup_11.feature`](../../opf/opf_consent_scope_enforcement_followup_11.feature) (`6` executable scenarios backed by `Opf147ConsentScopeObservabilityCucumberRunnerTest`, `Opf147ConsentScopeObservabilityScenarioDriver`, and `Opf147ConsentScopeObservabilityStepDefinitions`).

### Construction
- **C1 Spec-Driven Red-First TDD:**
  - **RED:** Committed [`opf/opf_consent_scope_enforcement_followup_11.feature`](../../opf/opf_consent_scope_enforcement_followup_11.feature), Cucumber runner/driver/steps, `ConsentScopeObservabilityTest`, and `ConsentScopeObservabilityControllerTest` prior to production implementation and verified compile/test failure on missing OPF-147 symbols.
  - **GREEN:** Implemented pure domain taxonomy/redaction/snapshot models, outbound `ConsentScopeObservabilityPort`, fail-safe `ConsentScopeEnforcementService` instrumentation, bounded `InMemoryConsentScopeObservabilityAdapter`, enriched `ConsentScopeEnforcementController` endpoints and observable error headers, Twelve-Factor `PartyModuleProperties` / `application.yml` configuration, OTel/Grafana observability pack updates, and OpenAPI 3.1 contract entries with zero deleted, skipped, or weakened tests.
- **C2 Quality, Coverage & I/O Budget Gates:**
  - Bundle-wide and per-module JaCoCo coverage verified `>= 85%` (`>= 86%` in `identity-access/party-data-service`, `>= 90%` in `com.xbank.opf.party.infrastructure.config.security`), and every added/modified OPF-147 class verified `>= 95%` LINE and INSTRUCTION coverage.
  - Layer 1 I/O budget gates verified in both unit and BDD suites: bounded ring buffer (`<= maxRecentFailures`), fixed 1024-sample latency window, `<= 1` repository read per request (zero N+1 loops), `< 500 ms` burst latency, and zero filesystem scans (`Files.walk`, `Files.list`, `java.io.File`).

### Operations
- **O1 Rollout & Rollback:** Backward-compatible optional `traceparent` header, backward-compatible enriched JSON error fields, and `opf.consent-observability.enabled` (`OPF_CONSENT_OBSERVABILITY_ENABLED`) kill switch enable staged rollout (`1% -> 10% -> 100%`) and instant rollback without breaking existing AISP callers.
- **O2 Monitoring & Operational Diagnostics:**
  - `GET /open-banking/v3.1/aisp/consents/diagnostics` returns `ConsentObservabilitySnapshot` (`healthStatus`, `auditChainVerified`, counters, `denialRate`, `p95LatencyMicros`, `maxLatencyMicros`, `telemetrySinkFailures`, `reasonCodeCounts`, `failureCategoryCounts`, bounded `recentFailures`) plus `X-Observability-Health`, `X-FAPI-Interaction-ID`, and `traceparent`.
  - `GET /open-banking/v3.1/aisp/consents/{consentId}/diagnostics/failures?limit=20` returns bounded redacted per-consent failure telemetry (enforcing `1 <= limit <= maxRecentFailures`).
  - All enforcement error responses emit `traceparent`, `X-Consent-Failure-Category`, `X-Consent-Retryable`, and `X-Audit-Chain-Hash` headers alongside structured error fields (`failureCategory`, `retryable`, `traceId`, `traceparent`).
- **O3 Change Governance:** PR opened from `feat/opf_147-opf_consent_scope_enforcement_followup_11` targeting `master` with free self-hosted CI; zero merge, self-approval, deploy, or service restart performed.

---

## 2. Twelve-Factor Compliance Table

| Factor | Status | Evidence |
|---|---|---|
| I. Codebase | PASS | Single `COPUR/OPF_Agentive_Platform_V4` codebase; zero environment-specific branches in consent observability code |
| II. Dependencies | PASS | Zero new Maven or npm dependencies introduced; Java 25 LTS & Spring Boot `4.2.1` enforced by `maven-enforcer-plugin` |
| III. Config | PASS | `opf.consent-observability.*` externalized via env placeholders in `application.yml` and validated by `@Validated PartyModuleProperties` (`scripts/validate_service_capacity_12factor.py` PASS) |
| IV. Backing services | PASS | MongoDB (`${MONGODB_URI}`) and OTLP (`${OTEL_EXPORTER_OTLP_ENDPOINT}`) remain externalized attached resources; telemetry sink errors isolated fail-safe |
| V. Build, release, run | PASS | Immutable Maven JAR built via `mvn verify`; zero build/install steps at container startup |
| VI. Processes | PASS | Stateless Spring Security filter chain (`SessionCreationPolicy.STATELESS`); bounded in-process observability ring buffers hold zero session state |
| VII. Port binding | PASS | Binds `${SERVER_PORT:8081}` with `server.request.header.forwarded.strategy: framework` |
| VIII. Concurrency | PASS | Java 25 virtual threads (`spring.threads.virtual.enabled: true`), bounded 64-stripe locks, optimistic CAS versioning, thread-safe bounded telemetry adapter |
| IX. Disposability | PASS | Graceful shutdown (`30s`) and fail-safe telemetry sink isolation prevent dropped enforcement guarantees on interruption |
| X. Dev/prod parity | PASS | Identical domain/application observability contract and W3C `traceparent` / OTel collector PII redaction across local and production profiles |
| XI. Logs | PASS | Unbuffered structured SLF4J stdout console logging with W3C `traceId`/`spanId` and redacted correlation fields; zero `System.out`/`System.err` or local log files |
| XII. Admin processes | PASS | Operational diagnostics and per-consent failure inspection execute through authenticated FAPI2 endpoints with bounded query limits and kill-switch protection |
