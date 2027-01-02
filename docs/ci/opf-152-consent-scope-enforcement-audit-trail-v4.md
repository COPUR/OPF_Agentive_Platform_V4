# OPF-152: Open Finance Consent Scope Validation & Fail-Closed Token Enforcement — Audit Trail (Follow-Up 15)

- **Feature Card:** `OPF-152` (`UC-OPF-03` / `OPF-FS-03` / `OPF-F11`, TaskId `u7vm5k01wd1gvz0h2st515qx`, Band `S3`)
- **Choreography Reference:** [`docs/system_architecture_v4.md`](../system_architecture_v4.md)
- **Gherkin Specification:** [`opf/opf_consent_scope_enforcement_followup_15.feature`](../../opf/opf_consent_scope_enforcement_followup_15.feature)
- **OpenAPI 3.1 Contract:** [`docs/api/opf-agentive-platform-v4-api-contract-v0.1.0-openapi-3.1.yaml`](../api/opf-agentive-platform-v4-api-contract-v0.1.0-openapi-3.1.yaml)
- **Functional Size (COSMIC / ISO 19761):** `9 CFP` (`2 E + 3 R + 2 W + 2 X`: `FP1` Consent scope authorization check `5 CFP`, `FP2` Out-of-scope rejection and audit `4 CFP`; separate squad estimate `3 SP`)
- **Debt Clearance:**
  - `DEBT-OPF-27E0A257` & `DEBT-OPF-E43C7690`: Replaced boilerplate repo/PR meta-steps with executable domain-specific anchored SHA-256 hash-chain retention, mid-chain tamper pinpointing, bounded cursor-paginated & filtered audit queries, kill-switch isolation, and Layer 1 I/O budget scenarios in [`opf/opf_consent_scope_enforcement_followup_15.feature`](../../opf/opf_consent_scope_enforcement_followup_15.feature), backed by real Cucumber JVM step definitions (`Opf152ConsentScopeAuditCucumberRunnerTest`, `Opf152ConsentScopeAuditScenarioDriver`, `Opf152ConsentScopeAuditStepDefinitions`).
  - `DEBT-OPF-BAA98FBB`: Enforced explicit Layer 1 I/O budget gates (bounded rolling audit retention via `opf.consent-audit.max-entries`, O(1) per-consent index eliminating global O(N) scans, bounded query pages via `opf.consent-audit.max-query-items`, `0` consent repository reads during audit queries/verifications, `< 500 ms` burst latency, and static verification of zero `Files.walk` / `Files.list` / `java.io.File` filesystem scans).

---

## 1. AIDLC & BDAT Phase Traceability

### Inception
- **I1 Intention:** Upgrade Open Finance consent scope enforcement audit trail persistence and compliance verification inside the single-domain `identity-access/party-data-service` hexagonal boundary with anchored bounded rolling retention, tamper-pinpointing cryptographic verification reports, filtered cursor-paginated queries, and Layer 3 query kill-switch controls that never interrupt fail-closed audit writes.
- **I2 Requirements & Vision:**
  - Rolling bounded retention (`opf.consent-audit.max-entries`) caps memory growth while advancing `anchorSequence` and `anchorPreviousHash` so SHA-256 hash-chain verification remains cryptographically intact across evictions.
  - Cryptographic verification reports (`ConsentScopeAuditVerificationReport`, `GET /open-banking/v3.1/aisp/consents/{consentId}/audit-trail/verify`) verify every retained link from the anchor and pinpoint the exact `firstBrokenSequence` and `failureDetail` on tampering or sequence discontinuity.
  - Filtered, cursor-paginated queries (`GET /open-banking/v3.1/aisp/consents/{consentId}/audit-trail?limit=&outcome=&interactionId=&afterSequence=`) enforce `opf.consent-audit.max-query-items` bounds (`400 Bad Request` on invalid outcome/cursor/limit) and emit `X-Audit-Chain-Hash` and `X-Audit-Chain-Verified` headers.
  - Layer 3 kill switch (`opf.consent-audit.query-enabled=false`) fails closed with HTTP `503 Service Unavailable` (`CONSENT_AUDIT_QUERY_DISABLED`, preserving W3C `traceparent`) on read/verify endpoints while keeping fail-closed audit appends uninterrupted.
- **I3 Business Architecture (BDAT Business View):** Supports regulated Open Finance compliance auditing and non-repudiation (`UC-OPF-03` / `OPF-FS-03` / `OPF-F11`) under BIAN single-domain ownership.
- **I4 Data Architecture (BDAT Data View):** Pure Java 25 immutable domain models (`ConsentScopeAuditQuery`, `ConsentScopeAuditPage`, `ConsentScopeAuditVerificationReport`, `ConsentAuditQueryDisabledException`) enforce strict validation bounds with zero framework leakage.
- **I5 Application Architecture (BDAT Application View):** Extended `ConsentScopeAuditPort` (backward-compatible default methods), `EnforceConsentScopeUseCase`, and `ConsentScopeEnforcementService` with `queryAuditTrail`, `verifyAuditTrail`, and `maxAuditQueryItems` while preserving all existing signatures and constructors.
- **I6 Technology Architecture (BDAT Technology View):** Java 25 LTS (`--release 25`), Spring Boot `4.2.1`, O(1) per-consent indexed `InMemoryConsentScopeAuditAdapter`, enriched `ConsentScopeEnforcementController`, and validated Twelve-Factor `opf.consent-audit.*` properties in `PartyModuleProperties`, `PartyCapacityConfig`, and `application.yml`.
- **I7 Governance & Scale Testing:** Layer 1 per-PR I/O budget assertions (`ConsentScopeAuditTrailFollowupTest` and `@audit @io-budget`), Layer 3 kill switch, validated Twelve-Factor bounds, and OpenAPI 3.1 contract verification.
- **I8 Gherkin / SDD-BDD Specification:** Recorded in [`opf/opf_consent_scope_enforcement_followup_15.feature`](../../opf/opf_consent_scope_enforcement_followup_15.feature) (`6` executable scenarios).

### Construction
- **C1 Spec-Driven Red-First TDD:** Committed Gherkin, BDD, unit, and WebMvc tests first (verified RED compile failure), then implemented domain, port, adapter, service, controller, config, OpenAPI, and docs to GREEN with zero deleted, skipped, or weakened tests.
- **C2 Quality, Coverage & I/O Budget Gates:** Verified `>= 85%` bundle and per-module JaCoCo coverage (`>= 86%` in `identity-access/party-data-service`), cumulative MVP-3 manifest, zero filesystem scans, `0` consent repo reads on audit queries, and `< 500 ms` burst latency.

### Operations
- **O1 Rollout & Rollback:** Backward-compatible optional query parameters on `/audit-trail`, additive `/audit-trail/verify` endpoint, and `OPF_CONSENT_AUDIT_QUERY_ENABLED` kill switch enable safe staged rollout and instant query rollback without affecting enforcement or audit writes.
- **O2 Endpoints & Contracts:**
  - `GET /open-banking/v3.1/aisp/consents/{consentId}/audit-trail` — optional `limit`, `outcome`, `interactionId`, `afterSequence`, returns `X-Audit-Chain-Hash`, `X-Audit-Chain-Verified`, pagination & anchor metadata.
  - `GET /open-banking/v3.1/aisp/consents/{consentId}/audit-trail/verify` — cryptographic hash-chain integrity report with `firstBrokenSequence` pinpointing.
- **O3 Change Governance:** PR targeting `master` from `feat/opf_152-opf_consent_scope_enforcement_followup_15` with free self-hosted CI; zero merge, self-approval, deploy, or service restart performed.

---

## 2. Twelve-Factor Compliance Table

| Factor | Status | Evidence |
|---|---|---|
| I. Codebase | PASS | Single `COPUR/OPF_Agentive_Platform_V4` codebase; zero environment-specific branches |
| II. Dependencies | PASS | Zero new Maven or npm dependencies; Java 25 LTS & Spring Boot `4.2.1` enforced by `maven-enforcer-plugin` |
| III. Config | PASS | `opf.consent-audit.*` externalized via env placeholders in `application.yml` and validated by `@Validated PartyModuleProperties` (`scripts/validate_service_capacity_12factor.py` PASS) |
| IV. Backing services | PASS | MongoDB (`${MONGODB_URI}`) and OTLP (`${OTEL_EXPORTER_OTLP_ENDPOINT}`) remain externalized attached resources behind hexagonal ports |
| V. Build, release, run | PASS | Immutable Maven JAR built via `mvn verify`; zero build/install steps at container startup |
| VI. Processes | PASS | Stateless Spring Security filter chain (`SessionCreationPolicy.STATELESS`); bounded audit adapter abstracted behind `ConsentScopeAuditPort` |
| VII. Port binding | PASS | Binds `${SERVER_PORT:8081}` with `server.request.header.forwarded.strategy: framework` |
| VIII. Concurrency | PASS | Java 25 virtual threads (`spring.threads.virtual.enabled: true`), thread-safe synchronized audit chain & per-consent index |
| IX. Disposability | PASS | Graceful shutdown (`30s`), anchored bounded retention prevents unbounded memory growth |
| X. Dev/prod parity | PASS | Identical domain/application audit verification, SHA-256 hash chaining, and query bounds across profiles |
| XI. Logs | PASS | Unbuffered structured SLF4J stdout console logging with W3C `traceId`/`spanId`; zero `System.out`/`System.err` or local log files |
| XII. Admin processes | PASS | Authenticated FAPI2 `/audit-trail` and `/audit-trail/verify` endpoints with Layer 3 query kill switch |
