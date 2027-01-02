# OPF-154: Open Finance Consent Scope Validation & Fail-Closed Token Enforcement — Input Validation (Follow-Up 17)

- **Feature Card:** `OPF-154` (`UC-OPF-03` / `OPF-FS-03` / `OPF-F11`, TaskId `wvfp4aqpjy5ca2donvalmviw`, Band `S3`)
- **Choreography Reference:** [`docs/system_architecture_v4.md`](../system_architecture_v4.md)
- **Gherkin Specification:** [`opf/opf_consent_scope_enforcement_followup_17.feature`](../../opf/opf_consent_scope_enforcement_followup_17.feature)
- **OpenAPI 3.1 Contract:** [`docs/api/opf-agentive-platform-v4-api-contract-v0.1.0-openapi-3.1.yaml`](../api/opf-agentive-platform-v4-api-contract-v0.1.0-openapi-3.1.yaml)
- **Functional Size (COSMIC / ISO 19761):** `9 CFP` (`2 E + 3 R + 2 W + 2 X`: `FP1` Consent scope authorization check `5 CFP`, `FP2` Out-of-scope rejection and audit `4 CFP`; separate squad estimate `3 SP`)
- **Debt Clearance:**
  - `DEBT-OPF-27E0A257` & `DEBT-OPF-E43C7690`: Replaced boilerplate repo/PR Gherkin with 6 executable domain-specific input validation scenarios covering malformed identifiers (`consentId`, `accountId`), CRLF/bearer-leaking `X-FAPI-Interaction-ID` headers, oversized/duplicate/empty-delimited OAuth scopes, negative CAS `expectedVersion` values, multi-defect preflight validation, Layer 3 kill-switch semantics, and Layer 1 zero-I/O rejection budgets in [`opf/opf_consent_scope_enforcement_followup_17.feature`](../../opf/opf_consent_scope_enforcement_followup_17.feature), backed by real Cucumber JVM step definitions (`Opf154ConsentScopeInputValidationStepDefinitions` and `Opf154ConsentScopeInputValidationScenarioDriver`).
  - `DEBT-OPF-BAA98FBB`: Enforced explicit Layer 1 I/O budget gates (linear O(n) single-pass character-class validation without backtracking regexes, `0` repository reads and `0` balance fetches on malformed inputs, `<= 1` repository read per valid request, `< 500 ms` burst latency, and static verification of zero `Files.walk` / `Files.list` / `java.io.File` filesystem scans on request paths).

---

## 1. AIDLC & BDAT Phase Traceability

### Inception
- **I1 Intention:** Harden Open Finance consent scope validation, balance retrieval enforcement, atomic revocation, idempotency lookup, audit/diagnostic queries, and preflight input validation inside the single-domain `identity-access/party-data-service` hexagonal boundary so malformed identifiers, control characters / CRLF injection headers, credential-leaking correlation headers, oversized/duplicate/empty-delimited scopes, negative CAS versions, and malformed JSON/query payloads fail closed before any repository or backing-store I/O with auditable outcomes and zero state corruption.
- **I2 Requirements & Vision:**
  - Validate `consentId`, `accountId`, `X-FAPI-Interaction-ID`, `Idempotency-Key`, `If-Match`, `expectedVersion`, `requestedScope`, and `traceparent` deterministically in linear O(n) time before striped lock acquisition or repository lookup (`0` repository reads on malformed inputs).
  - Preserve fail-closed token preconditions (`TOKEN_UNAUTHENTICATED`, `TOKEN_NOT_CLIENT_BOUND`, `TOKEN_EXPIRED`, `TOKEN_CONSENT_MISMATCH`), scope overreach (`CONSENT_SCOPE_INSUFFICIENT`), and expired consent (`CONSENT_EXPIRED`) HTTP `403` audited rejections.
  - Sanitize unsafe/control-char/credential-bearing fields before appending to the immutable SHA-256 audit chain and never reflect unsafe `X-FAPI-Interaction-ID` headers in HTTP responses.
  - Normalize valid comma-delimited multi-scope requests (e.g., `"balances, accounts"`) into canonical OAuth scope tokens so token-scope checks match reliably while rejecting empty comma segments, duplicates, and token-count overflows.
  - Return structured `400 Bad Request` (`VALIDATION_FAILURE`, `retryable=false`, W3C `traceparent`) for malformed JSON payloads (`MALFORMED_REQUEST_PAYLOAD`), invalid query parameter types (`INVALID_QUERY_PARAMETER`), malformed read-endpoint `consentId` (`INVALID_CONSENT_ID`), and invalid preflight reports.
  - Provide a dedicated authenticated preflight endpoint (`POST /open-banking/v3.1/aisp/consents/{consentId}/validate-input`) aggregating all field violations with zero repository reads and governed by a Layer 3 kill switch (`opf.consent-input-validation.enabled` -> HTTP `503 CONSENT_INPUT_VALIDATION_DISABLED`) that never weakens core fail-closed enforcement.
- **I3 Business Architecture (BDAT Business View):** Supports regulated Open Finance AISP/PISP input hygiene and fail-closed token/consent enforcement (`UC-OPF-03` / `OPF-FS-03` / `OPF-F11`) under BIAN single-domain Party/Consent ownership (`EnforceConsentScopeUseCase`).
- **I4 Data Architecture (BDAT Data View):** Pure Java 25 immutable domain models with zero framework imports: `ConsentInputValidationPolicy`, `ConsentInputViolation`, `ConsentInputValidationReport`, `ConsentInputValidationDisabledException`, `ConsentInputValidator`, and extended `ConsentEnforcementFailureCategory` (`INPUT_VALID` -> `NONE`; `INVALID_CONSENT_ID`, `INVALID_ACCOUNT_ID`, `INVALID_INTERACTION_ID`, `INVALID_EXPECTED_VERSION`, `INVALID_TRACEPARENT`, `INVALID_OPERATION`, `MALFORMED_REQUEST_PAYLOAD`, `INVALID_QUERY_PARAMETER` -> `VALIDATION_FAILURE`; `CONSENT_INPUT_VALIDATION_DISABLED` -> `SYSTEM_FAILURE`).
- **I5 Application Architecture (BDAT Application View):** Extended `EnforceConsentScopeUseCase` and `ConsentScopeEnforcementService` backward-compatibly with `ConsentInputValidationPolicy`, unified pre-I/O input validation across `enforceScope`, `enforceAndReadBalances` (both unkeyed and keyed paths), `revokeConsent`, `getIdempotencyRecord` (including token consent binding), `getAuditTrail`, `getRecentFailures`, and preflight `validateEnforcementInput`.
- **I6 Technology Architecture (BDAT Technology View):** Java 25 LTS (`--release 25`), Spring Boot `4.2.1`, stateless OAuth2 + RFC 8705 mTLS resource-server protection in `ApiSecurityConfig` (`/open-banking/v3.1/aisp/consents/**`), hardened `ConsentScopeEnforcementController` (`POST /{consentId}/validate-input`, `HttpMessageNotReadableException`, `MethodArgumentTypeMismatchException`, `ConsentInputValidationDisabledException`, `traceparent` propagation on 400/404/503), and validated Twelve-Factor `opf.consent-input-validation.*` properties in `PartyModuleProperties`, `PartyCapacityConfig`, and `application.yml`.
- **I7 Governance & Scale Testing:** Layer 1 per-PR I/O budget assertions (`ConsentScopeInputValidationTest` and `@validation @io-budget`), Layer 3 kill switch (`opf.consent-input-validation.enabled`), validated Twelve-Factor config bounds, OpenAPI 3.1 contract parity, and hexagonal module-boundary verification.
- **I8 Gherkin / SDD-BDD Specification:** Recorded in [`opf/opf_consent_scope_enforcement_followup_17.feature`](../../opf/opf_consent_scope_enforcement_followup_17.feature) (`6` executable scenarios backed by `Opf154ConsentScopeInputValidationCucumberRunnerTest`, `Opf154ConsentScopeInputValidationScenarioDriver`, and `Opf154ConsentScopeInputValidationStepDefinitions`).

### Construction
- **C1 Spec-Driven Red-First TDD:**
  - **RED:** Committed [`opf/opf_consent_scope_enforcement_followup_17.feature`](../../opf/opf_consent_scope_enforcement_followup_17.feature), Cucumber runner/driver/steps, `ConsentScopeInputValidationTest`, and `ConsentScopeInputValidationControllerTest` prior to production implementation and verified expected RED compile failure (`RED_EXIT=1`) on missing OPF-154 symbols.
  - **GREEN:** Implemented pure domain validation models/validator/taxonomy, backward-compatible `EnforceConsentScopeUseCase` and `ConsentScopeEnforcementService` validation & preflight flows, hardened `ConsentScopeEnforcementController`, Twelve-Factor `PartyModuleProperties` / `PartyCapacityConfig` / `application.yml`, and OpenAPI 3.1 contract updates with zero deleted, skipped, or weakened tests.
- **C2 Quality, Coverage & I/O Budget Gates:**
  - Bundle-wide and per-module JaCoCo coverage verified `>= 85%` (`>= 86%` in `identity-access/party-data-service`, `>= 90%` in `com.xbank.opf.party.infrastructure.config.security`), and every added/modified OPF-154 class verified high LINE and INSTRUCTION coverage.
  - Layer 1 I/O budget gates verified in both unit and BDD suites: `0` repository reads and `0` balance fetches on malformed inputs, `<= 1` repository read per valid request, `< 500 ms` burst latency, and zero filesystem scans (`Files.walk`, `Files.list`, `java.io.File`).

### Operations
- **O1 Rollout & Rollback:** `opf.consent-input-validation.*` properties (`OPF_CONSENT_INPUT_VALIDATION_ENABLED`, `OPF_CONSENT_INPUT_STRICT_TRACEPARENT`, `OPF_CONSENT_INPUT_REJECT_DUPLICATE_SCOPES`, and bounded length/token caps) enable staged rollout (`1% -> 10% -> 100%`) and instant rollback via the Layer 3 kill switch while preserving core fail-closed token/scope enforcement.
- **O2 Endpoints & Contracts:**
  - `POST /open-banking/v3.1/aisp/consents/{consentId}/validate-input` — authenticated zero-I/O preflight input validator (`200 VALID`, `400 INVALID` with aggregated `violations[]`, `401`, `403`, `503 CONSENT_INPUT_VALIDATION_DISABLED`).
  - `POST /open-banking/v3.1/aisp/consents/{consentId}/enforce`, `GET .../accounts/{accountId}/balances`, `POST .../revoke`, `GET .../idempotency/{idempotencyKey}` — hardened pre-I/O input validation (`403 VALIDATION_FAILURE` audited in SHA-256 hash chain; `400 MALFORMED_REQUEST_PAYLOAD` on unreadable JSON).
  - `GET /open-banking/v3.1/aisp/consents/{consentId}/audit-trail`, `GET .../diagnostics/failures` — strict `consentId` and query-parameter type validation (`400 INVALID_CONSENT_ID` / `INVALID_QUERY_PARAMETER`).
- **O3 Change Governance:** PR opened from `feat/opf_154-opf_consent_scope_enforcement_followup_17` targeting `master` with free self-hosted CI; zero merge, self-approval, deploy, or service restart performed.

---

## 2. Twelve-Factor Compliance Table

| Factor | Status | Evidence |
|---|---|---|
| I. Codebase | PASS | Single `COPUR/OPF_Agentive_Platform_V4` codebase; zero environment-specific branches in input validation code |
| II. Dependencies | PASS | Zero new Maven or npm dependencies introduced; Java 25 LTS & Spring Boot `4.2.1` enforced by `maven-enforcer-plugin` |
| III. Config | PASS | `opf.consent-input-validation.*` externalized via env placeholders in `application.yml` and validated by `@Validated PartyModuleProperties` (`scripts/validate_service_capacity_12factor.py` PASS) |
| IV. Backing services | PASS | MongoDB (`${MONGODB_URI}`) and OTLP (`${OTEL_EXPORTER_OTLP_ENDPOINT}`) remain externalized attached resources behind hexagonal ports |
| V. Build, release, run | PASS | Immutable Maven JAR built via `mvn verify`; zero build/install steps at container startup |
| VI. Processes | PASS | Stateless Spring Security filter chain (`SessionCreationPolicy.STATELESS`) and stateless `ConsentInputValidator` with zero local-disk state |
| VII. Port binding | PASS | Binds `${SERVER_PORT:8081}` with `server.request.header.forwarded.strategy: framework` |
| VIII. Concurrency | PASS | Java 25 virtual threads (`spring.threads.virtual.enabled: true`); pure lock-free O(n) pre-validation executes before acquiring striped consent locks |
| IX. Disposability | PASS | Graceful shutdown (`30s`); preflight validation performs zero mutations and leaves zero partial state |
| X. Dev/prod parity | PASS | Identical domain `ConsentInputValidator`, `ConsentInputValidationPolicy`, and `ConsentEnforcementFailureCategory` taxonomy across local and production profiles |
| XI. Logs | PASS | Unbuffered structured SLF4J stdout console logging with W3C `traceId`/`spanId` and redacted/sanitized correlation fields; zero `System.out`/`System.err` or local log files |
| XII. Admin processes | PASS | Preflight input validation and diagnostics execute through authenticated FAPI2 endpoints governed by validated configuration and kill-switch controls |
