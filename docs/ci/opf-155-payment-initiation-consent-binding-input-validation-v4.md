# OPF-155: Open Finance Payment Initiation Consent Binding & Replay Protection — Input Validation (Follow-Up 18)

- **Feature Card:** `OPF-155` (`UC-OPF-03` / `OPF-FS-03` / `OPF-F11`, TaskId `m4xkykjx93i6ak2gjw830v3m`, Band `S3`)
- **Choreography Reference:** [`docs/system_architecture_v4.md`](../system_architecture_v4.md)
- **Gherkin Specification:** [`opf/opf_payment_initiation_consent_binding_followup_18.feature`](../../opf/opf_payment_initiation_consent_binding_followup_18.feature)
- **OpenAPI 3.1 Contract:** [`docs/api/opf-agentive-platform-v4-api-contract-v0.1.0-openapi-3.1.yaml`](../api/opf-agentive-platform-v4-api-contract-v0.1.0-openapi-3.1.yaml)
- **Functional Size (COSMIC / ISO 19761):** `9 CFP` (`2 E + 3 R + 2 W + 2 X`: `FP1` Payment consent binding verification `5 CFP`, `FP2` Consent replay rejection and audit `4 CFP`; separate squad estimate `5 SP`)
- **Debt Clearance:**
  - `DEBT-OPF-27E0A257` & `DEBT-OPF-E43C7690`: Replaced boilerplate repo/PR Gherkin with 6 executable domain-specific payment input validation scenarios covering ISO 13616 / Mod-97 creditor IBAN verification, ISO 4217 currency allowlists, bounded payment amount & decimal scale with scientific-exponent DoS guards, identifier/header hygiene (`consentId`, `Idempotency-Key`, `X-FAPI-Interaction-ID`, `traceparent`), preflight violation aggregation with masked IBAN hygiene, Layer 3 kill-switch semantics, and Layer 1 zero-I/O rejection budgets in [`opf/opf_payment_initiation_consent_binding_followup_18.feature`](../../opf/opf_payment_initiation_consent_binding_followup_18.feature), backed by real Cucumber JVM step definitions (`Opf155PaymentConsentInputValidationStepDefinitions` and `Opf155PaymentConsentInputValidationScenarioDriver`).
  - `DEBT-OPF-BAA98FBB`: Enforced explicit Layer 1 I/O budget gates (linear O(n) single-pass validation with streaming Mod-97 IBAN verification and zero `BigInteger`/regex backtracking, `0` repository reads and `0` binding writes on malformed payment payloads, `<= 1` repository read per valid request, `< 500 ms` burst latency, and static verification of zero `Files.walk` / `Files.list` / `java.io.File` filesystem scans on request paths).

---

## 1. AIDLC & BDAT Phase Traceability

### Inception
- **I1 Intention:** Harden Open Finance PISP single-use payment initiation consent binding, idempotency replay protection, audit trail queries, failure diagnostics, and preflight input validation inside the single-domain `identity-access/party-data-service` hexagonal boundary so invalid IBANs, unsupported currencies, over-limit or excessive-scale or scientific-exponent amounts, malformed identifiers/headers, and malformed JSON/query payloads fail closed before any repository or binding-store I/O with auditable outcomes and zero state corruption.
- **I2 Requirements & Vision:**
  - Validate `consentId`, `Idempotency-Key`, `creditorAccount` (ISO 13616 format `15..34` alphanumeric + streaming ISO 7064 Mod-97 checksum), `amount` (strictly positive, safe exponent/precision bounds preventing `BigDecimal.toPlainString()` OOM DoS, configurable decimal scale and maximum limit), `currency` (3-letter ASCII ISO 4217 allowlist), `X-FAPI-Interaction-ID` (no CRLF/control chars/credential leaks), and `traceparent` deterministically in O(n) time before repository lookup (`0` repository reads on malformed inputs).
  - Preserve fail-closed single-use consent replay protection (`CONSENT_ALREADY_CONSUMED`), idempotency payload conflict detection (`409 IDEMPOTENCY_PAYLOAD_CONFLICT`), and token consent binding (`403 CONSENT_TOKEN_MISMATCH`) with SHA-256 hash-chained audit evidence.
  - Sanitize unsafe/control-char/credential-bearing fields before appending to the immutable audit chain, mask creditor IBANs (`AE07****3456`) in preflight validation reports, and never reflect unsafe `X-FAPI-Interaction-ID` headers in HTTP responses.
  - Return structured `400 Bad Request` (`VALIDATION_FAILURE`, `retryable=false`, W3C `traceparent`) for malformed JSON payloads (`MALFORMED_REQUEST_PAYLOAD`), invalid query parameter types (`INVALID_QUERY_PARAMETER`), malformed read-endpoint `consentId` (`INVALID_CONSENT_ID`) or `idempotencyKey` (`INVALID_IDEMPOTENCY_KEY`), and invalid preflight reports.
  - Provide a dedicated authenticated preflight endpoint (`POST /open-banking/v3.1/pisp/consents/{consentId}/validate-input`) aggregating all field violations with zero repository reads and governed by a Layer 3 kill switch (`opf.payment-input-validation.enabled` -> HTTP `503 PAYMENT_INPUT_VALIDATION_DISABLED`) that never weakens core single-use consent binding or replay protection.
- **I3 Business Architecture (BDAT Business View):** Supports regulated Open Finance PISP payment initiation input hygiene and fail-closed consent replay protection (`UC-OPF-03` / `OPF-FS-03` / `OPF-F11`) under BIAN single-domain Party/Consent ownership (`BindPaymentInitiationConsentUseCase`).
- **I4 Data Architecture (BDAT Data View):** Pure Java 25 immutable domain models with zero framework imports: `PaymentInputValidationPolicy`, `PaymentInputViolation`, `PaymentInputValidationReport`, `PaymentInputValidationDisabledException`, `PaymentInputValidator`, hardened `PaymentInitiationBindingRequest.payloadFingerprint()` (exponent DoS guard + uppercase IBAN canonicalization), and extended `PaymentBindingFailureCategory` (`PAYMENT_INPUT_VALID` -> `NONE`; `INVALID_CONSENT_ID`, `INVALID_IDEMPOTENCY_KEY`, `INVALID_CREDITOR_ACCOUNT`, `INVALID_PAYMENT_AMOUNT`, `INVALID_CURRENCY`, `INVALID_INTERACTION_ID`, `INVALID_TRACEPARENT`, `MALFORMED_REQUEST_PAYLOAD`, `INVALID_QUERY_PARAMETER` -> `VALIDATION_FAILURE`; `PAYMENT_INPUT_VALIDATION_DISABLED` -> `SYSTEM_FAILURE`).
- **I5 Application Architecture (BDAT Application View):** Extended `BindPaymentInitiationConsentUseCase` and `PaymentInitiationConsentBindingService` backward-compatibly with `PaymentInputValidationPolicy`, pre-I/O input validation across `initiatePayment`, `getAuditTrail`, `getAuditTrailByIdempotencyKey`, `getRecentFailures`, and preflight `validatePaymentInput`.
- **I6 Technology Architecture (BDAT Technology View):** Java 25 LTS (`--release 25`), Spring Boot `4.2.1`, stateless OAuth2 + RFC 8705 mTLS resource-server protection in `ApiSecurityConfig` (`/open-banking/v3.1/pisp/consents/**`), hardened `PaymentInitiationBindingController` (`POST /{consentId}/validate-input`, `HttpMessageNotReadableException`, `MethodArgumentTypeMismatchException`, `PaymentInputValidationDisabledException`, `traceparent` propagation on 400/503), and validated Twelve-Factor `opf.payment-input-validation.*` properties in `PartyModuleProperties`, `PartyCapacityConfig`, and `application.yml`.
- **I7 Governance & Scale Testing:** Layer 1 per-PR I/O budget assertions (`PaymentConsentBindingInputValidationTest` and `@validation @io-budget`), Layer 3 kill switch (`opf.payment-input-validation.enabled`), validated Twelve-Factor config bounds, OpenAPI 3.1 contract parity, and hexagonal module-boundary verification.
- **I8 Gherkin / SDD-BDD Specification:** Recorded in [`opf/opf_payment_initiation_consent_binding_followup_18.feature`](../../opf/opf_payment_initiation_consent_binding_followup_18.feature) (`6` executable scenarios backed by `Opf155PaymentConsentInputValidationCucumberRunnerTest`, `Opf155PaymentConsentInputValidationScenarioDriver`, and `Opf155PaymentConsentInputValidationStepDefinitions`).

### Construction
- **C1 Spec-Driven Red-First TDD:**
  - **RED:** Committed [`opf/opf_payment_initiation_consent_binding_followup_18.feature`](../../opf/opf_payment_initiation_consent_binding_followup_18.feature), Cucumber runner/driver/steps, `PaymentConsentBindingInputValidationTest`, and `PaymentConsentBindingInputValidationControllerTest` prior to production implementation and verified expected RED compile failure (`RED_EXIT=1`) on missing OPF-155 symbols.
  - **GREEN:** Implemented pure domain validation models/validator/taxonomy, scientific-exponent guard in `PaymentInitiationBindingRequest`, backward-compatible `BindPaymentInitiationConsentUseCase` and `PaymentInitiationConsentBindingService` validation & preflight flows, hardened `PaymentInitiationBindingController`, Twelve-Factor `PartyModuleProperties` / `PartyCapacityConfig` / `application.yml`, and OpenAPI 3.1 contract updates with zero deleted, skipped, or weakened tests.
- **C2 Quality, Coverage & I/O Budget Gates:**
  - Bundle-wide and per-module JaCoCo coverage verified `>= 85%` (`>= 86%` in `identity-access/party-data-service`, `>= 90%` in `com.xbank.opf.party.infrastructure.config.security`), and every added/modified OPF-155 class verified high LINE and INSTRUCTION coverage.
  - Layer 1 I/O budget gates verified in both unit and BDD suites: `0` repository reads and `0` binding writes on malformed payment payloads, `<= 1` repository read per valid request, `< 500 ms` burst latency, and zero filesystem scans (`Files.walk`, `Files.list`, `java.io.File`).

### Operations
- **O1 Rollout & Rollback:** `opf.payment-input-validation.*` properties (`OPF_PAYMENT_INPUT_VALIDATION_ENABLED`, `OPF_PAYMENT_INPUT_MAX_AMOUNT`, `OPF_PAYMENT_INPUT_MAX_AMOUNT_SCALE`, `OPF_PAYMENT_INPUT_REQUIRE_IBAN_CHECKSUM`, `OPF_PAYMENT_INPUT_ALLOWED_CURRENCIES`, `OPF_PAYMENT_INPUT_STRICT_TRACEPARENT`) enable staged rollout (`1% -> 10% -> 100%`) and instant rollback via the Layer 3 kill switch while preserving core single-use consent binding and replay protection.
- **O2 Endpoints & Contracts:**
  - `POST /open-banking/v3.1/pisp/consents/{consentId}/validate-input` — authenticated zero-I/O preflight payment input validator (`200 VALID` with masked IBAN and canonical SHA-256 fingerprint, `400 INVALID` with aggregated `violations[]`, `401`, `403`, `503 PAYMENT_INPUT_VALIDATION_DISABLED`).
  - `POST /open-banking/v3.1/pisp/consents/{consentId}/payments` — hardened pre-I/O payment binding validation (`201 Created`, `200 OK` replay, `400 MALFORMED_REQUEST_PAYLOAD`, `403 VALIDATION_FAILURE` / `REPLAY_VIOLATION` / `AUTH_FAILURE`, `409 IDEMPOTENCY_PAYLOAD_CONFLICT`).
  - `GET /open-banking/v3.1/pisp/consents/{consentId}/audit-trail`, `GET .../diagnostics/failures` — strict `consentId`, `idempotencyKey`, and query-parameter type validation (`400 INVALID_CONSENT_ID` / `INVALID_IDEMPOTENCY_KEY` / `INVALID_QUERY_PARAMETER`).
- **O3 Change Governance:** PR opened from `feat/opf_155-opf_payment_initiation_consent_binding_followup_18` targeting `master` with free self-hosted CI; zero merge, self-approval, deploy, or service restart performed.

---

## 2. Twelve-Factor Compliance Table

| Factor | Status | Evidence |
|---|---|---|
| I. Codebase | PASS | Single `COPUR/OPF_Agentive_Platform_V4` codebase; zero environment-specific branches in payment input validation code |
| II. Dependencies | PASS | Zero new Maven or npm dependencies introduced; Java 25 LTS & Spring Boot `4.2.1` enforced by `maven-enforcer-plugin` |
| III. Config | PASS | `opf.payment-input-validation.*` externalized via env placeholders in `application.yml` and validated by `@Validated PartyModuleProperties` (`scripts/validate_service_capacity_12factor.py` PASS) |
| IV. Backing services | PASS | MongoDB (`${MONGODB_URI}`) and OTLP (`${OTEL_EXPORTER_OTLP_ENDPOINT}`) remain externalized attached resources behind hexagonal ports |
| V. Build, release, run | PASS | Immutable Maven JAR built via `mvn verify`; zero build/install steps at container startup |
| VI. Processes | PASS | Stateless Spring Security filter chain (`SessionCreationPolicy.STATELESS`) and stateless `PaymentInputValidator` with zero local-disk state |
| VII. Port binding | PASS | Binds `${SERVER_PORT:8081}` with `server.request.header.forwarded.strategy: framework` |
| VIII. Concurrency | PASS | Java 25 virtual threads (`spring.threads.virtual.enabled: true`); lock-free O(n) pre-validation executes before atomic single-use binding |
| IX. Disposability | PASS | Graceful shutdown (`30s`); preflight validation performs zero mutations and leaves zero partial state |
| X. Dev/prod parity | PASS | Identical domain `PaymentInputValidator`, `PaymentInputValidationPolicy`, Mod-97 IBAN verification, and failure taxonomy across local and production profiles |
| XI. Logs | PASS | Unbuffered structured SLF4J stdout console logging with W3C `traceId`/`spanId`, masked IBANs, and redacted correlation fields; zero `System.out`/`System.err` or local log files |
| XII. Admin processes | PASS | Preflight payment input validation and diagnostics execute through authenticated FAPI2 endpoints governed by validated configuration and kill-switch controls |
