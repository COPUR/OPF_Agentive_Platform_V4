# OPF-153: Open Finance Payment Initiation Consent Binding & Replay Protection — Audit Trail (Follow-Up 16)

- **Feature Card:** `OPF-153` (`UC-OPF-03` / `OPF-FS-03` / `OPF-F11`, TaskId `kdfqvfrkrkig8bxso3s4pptu`, Band `S3`)
- **Choreography Reference:** [`docs/system_architecture_v4.md`](../system_architecture_v4.md)
- **Gherkin Specification:** [`opf/opf_payment_initiation_consent_binding_followup_16.feature`](../../opf/opf_payment_initiation_consent_binding_followup_16.feature)
- **OpenAPI 3.1 Contract:** [`docs/api/opf-agentive-platform-v4-api-contract-v0.1.0-openapi-3.1.yaml`](../api/opf-agentive-platform-v4-api-contract-v0.1.0-openapi-3.1.yaml)
- **Functional Size (COSMIC / ISO 19761):** `9 CFP` (`2 E + 3 R + 2 W + 2 X`: `FP1` Payment consent binding verification `5 CFP`, `FP2` Consent replay rejection and audit `4 CFP`; separate squad estimate `5 SP`)
- **Debt Clearance:**
  - `DEBT-OPF-27E0A257` & `DEBT-OPF-E43C7690`: Replaced boilerplate repo/PR meta-steps with executable domain-specific anchored SHA-256 payment audit retention, mid-chain tamper pinpointing, bounded cursor-paginated & filtered payment audit queries, kill-switch isolation, and Layer 1 I/O budget scenarios in [`opf/opf_payment_initiation_consent_binding_followup_16.feature`](../../opf/opf_payment_initiation_consent_binding_followup_16.feature), backed by real Cucumber JVM step definitions (`Opf153PaymentConsentAuditCucumberRunnerTest`, `Opf153PaymentConsentAuditScenarioDriver`, `Opf153PaymentConsentAuditStepDefinitions`).
  - `DEBT-OPF-BAA98FBB`: Enforced explicit Layer 1 I/O budget gates (bounded rolling audit retention via `opf.payment-binding-audit.max-entries`, O(1) per-consent and per-idempotency-key indexes eliminating global O(N) scans, bounded query pages via `opf.payment-binding-audit.max-query-items`, `0` consent repository reads during payment audit queries/verifications, `< 500 ms` burst latency, and static verification of zero `Files.walk` / `Files.list` / `java.io.File` filesystem scans).

---

## 1. AIDLC & BDAT Phase Traceability

### Inception
- **I1 Intention:** Harden Open Finance PISP payment initiation consent binding compliance audit trails inside the single-domain `identity-access/party-data-service` hexagonal boundary with anchored bounded rolling retention, tamper-pinpointing cryptographic verification reports, bounded filtered cursor pagination, and a Layer 3 query kill switch that never interrupts fail-closed audit writes.
- **I2 Requirements & Vision:**
  - Rolling bounded retention (`opf.payment-binding-audit.max-entries`) caps memory growth while advancing `anchorSequence` and `anchorPreviousHash` so SHA-256 hash-chain verification stays cryptographically intact across evictions.
  - Cryptographic verification reports (`PaymentBindingAuditVerificationReport`, `GET /open-banking/v3.1/pisp/consents/{consentId}/audit-trail/verify`) verify every retained link from the anchor and pinpoint the exact `firstBrokenSequence` and `failureDetail` on tampering or sequence discontinuity, reporting per-consent `grantedCount`, `idempotentReplayCount`, and `deniedCount`.
  - Filtered, cursor-paginated queries (`GET /open-banking/v3.1/pisp/consents/{consentId}/audit-trail?idempotencyKey=&outcome=&interactionId=&afterSequence=&limit=`) enforce `opf.payment-binding-audit.max-query-items` bounds (`400 Bad Request` on invalid outcome/cursor/limit) while preserving `X-Audit-Chain-Hash` and adding `X-Audit-Chain-Verified`.
  - Layer 3 kill switch (`opf.payment-binding-audit.query-enabled=false`) fails closed with HTTP `503 Service Unavailable` (`PAYMENT_AUDIT_QUERY_DISABLED`, preserving W3C `traceparent`) on read/verify endpoints while keeping fail-closed payment audit appends uninterrupted.
- **I3 Business Architecture (BDAT Business View):** Supports regulated Open Finance PISP compliance auditing and non-repudiation (`UC-OPF-03` / `OPF-FS-03` / `OPF-F11`) under BIAN single-domain ownership.
- **I4 Data Architecture (BDAT Data View):** Pure Java 25 immutable domain models (`PaymentBindingAuditQuery`, `PaymentBindingAuditPage`, `PaymentBindingAuditVerificationReport`, `PaymentAuditQueryDisabledException`) enforce strict validation bounds with zero framework imports.
- **I5 Application Architecture (BDAT Application View):** Extended `PaymentConsentBindingAuditPort` (backward-compatible default methods), `BindPaymentInitiationConsentUseCase`, and `PaymentInitiationConsentBindingService` with `queryAuditTrail`, `verifyAuditTrail`, and `maxAuditQueryItems` while preserving all existing signatures and constructors.
- **I6 Technology Architecture (BDAT Technology View):** Java 25 LTS (`--release 25`), Spring Boot `4.2.1`, O(1) indexed `InMemoryPaymentConsentBindingAuditAdapter`, enriched `PaymentInitiationBindingController`, and validated Twelve-Factor `opf.payment-binding-audit.*` properties in `PartyModuleProperties`, `PartyCapacityConfig`, and `application.yml`.
- **I7 Governance & Scale Testing:** Layer 1 per-PR I/O budget assertions (`PaymentConsentBindingAuditTrailFollowupTest` and `@audit @io-budget`), Layer 3 kill switch, validated Twelve-Factor bounds, and OpenAPI 3.1 contract verification.
- **I8 Gherkin / SDD-BDD Specification:** Recorded in [`opf/opf_payment_initiation_consent_binding_followup_16.feature`](../../opf/opf_payment_initiation_consent_binding_followup_16.feature) (`6` executable scenarios).

### Construction
- **C1 Spec-Driven Red-First TDD:** Committed Gherkin, BDD, unit, and WebMvc tests first (verified RED compile failure), then implemented domain, port, adapter, service, controller, config, OpenAPI, and docs to GREEN with zero deleted, skipped, or weakened tests.
- **C2 Quality, Coverage & I/O Budget Gates:** Verified `>= 85%` bundle and per-module JaCoCo coverage (`>= 86%` in `identity-access/party-data-service`), cumulative MVP-3 manifest, zero filesystem scans, `0` consent repo reads on audit queries, and `< 500 ms` burst latency.

### Operations
- **O1 Rollout & Rollback:** Backward-compatible optional query parameters on `/audit-trail`, additive `/audit-trail/verify` endpoint, and `OPF_PAYMENT_AUDIT_QUERY_ENABLED` kill switch enable staged rollout and instant query rollback without affecting payment binding or audit writes.
- **O2 Endpoints & Contracts:**
  - `GET /open-banking/v3.1/pisp/consents/{consentId}/audit-trail` — optional `idempotencyKey`, `outcome`, `interactionId`, `afterSequence`, `limit`, returns `X-Audit-Chain-Hash`, `X-Audit-Chain-Verified`, pagination & anchor metadata.
  - `GET /open-banking/v3.1/pisp/consents/{consentId}/audit-trail/verify` — cryptographic hash-chain integrity report with `firstBrokenSequence` pinpointing.
- **O3 Change Governance:** PR targeting `master` from `feat/opf_153-opf_payment_initiation_consent_binding_followup_16` with free self-hosted CI; zero merge, self-approval, deploy, or service restart performed.

---

## 2. Twelve-Factor Compliance Table

| Factor | Status | Evidence |
|---|---|---|
| I. Codebase | PASS | Single `COPUR/OPF_Agentive_Platform_V4` codebase; zero environment-specific branches |
| II. Dependencies | PASS | Zero new Maven or npm dependencies; Java 25 LTS & Spring Boot `4.2.1` enforced by `maven-enforcer-plugin` |
| III. Config | PASS | `opf.payment-binding-audit.*` externalized via env placeholders in `application.yml` and validated by `@Validated PartyModuleProperties` (`scripts/validate_service_capacity_12factor.py` PASS) |
| IV. Backing services | PASS | MongoDB (`${MONGODB_URI}`) and OTLP (`${OTEL_EXPORTER_OTLP_ENDPOINT}`) remain externalized attached resources behind hexagonal ports |
| V. Build, release, run | PASS | Immutable Maven JAR built via `mvn verify`; zero build/install steps at container startup |
| VI. Processes | PASS | Stateless Spring Security filter chain (`SessionCreationPolicy.STATELESS`); bounded audit adapter abstracted behind `PaymentConsentBindingAuditPort` |
| VII. Port binding | PASS | Binds `${SERVER_PORT:8081}` with `server.request.header.forwarded.strategy: framework` |
| VIII. Concurrency | PASS | Java 25 virtual threads (`spring.threads.virtual.enabled: true`), thread-safe synchronized audit chain & per-consent/per-key indexes |
| IX. Disposability | PASS | Graceful shutdown (`30s`), anchored bounded retention prevents unbounded memory growth |
| X. Dev/prod parity | PASS | Identical domain/application audit verification, SHA-256 hash chaining, and query bounds across profiles |
| XI. Logs | PASS | Unbuffered structured SLF4J stdout console logging with W3C `traceId`/`spanId`; zero `System.out`/`System.err` or local log files |
| XII. Admin processes | PASS | Authenticated FAPI2 `/audit-trail` and `/audit-trail/verify` endpoints with Layer 3 query kill switch |
