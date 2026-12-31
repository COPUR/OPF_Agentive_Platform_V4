# OPF-73 UAE Open Finance v2.1 AML & Fraud Risk Indicators and Real-Time Monitoring Hooks Evidence

- **Card**: `OPF-73` (`[UAE-OF] AML and fraud risk indicators from TPPs, real-time monitoring hooks`)
- **Use Case / Feature**: `UC-OPF-BACKLOG` / `OPF-FS-BACKLOG` / `OPF-F-73`
- **Gherkin Specification**: [opf_73.feature](../../features/backlog/opf_73.feature) (`@OPF-73 @UC-OPF-BACKLOG @OPF-FS-BACKLOG @OPF-F-73 @kaneo-backlog @mvp3`)
- **OpenAPI 3.1 Contract**: [opf-agentive-platform-v4-api-contract-v0.1.0-openapi-3.1.yaml](../api/opf-agentive-platform-v4-api-contract-v0.1.0-openapi-3.1.yaml)
- **Owner**: Financial Crime, AML/Fraud Operations & Open Finance Payments Architecture Lead
- **Gate A Debt Cleared**:
  - `DEBT-OPF-27E0A257`: Replaced generic repo/PR boilerplate with pure, declarative, executable UAE Open Finance v2.1 AML/fraud domain scenarios in [opf_73.feature](../../features/backlog/opf_73.feature), wired to real Cucumber step definitions (`Opf73AmlFraudRiskHooksStepDefinitions`) and verified by `OpfGherkinAcceptanceLockedTest`.
  - `DEBT-OPF-BAA98FBB`: Completed and enforced the untruncated standards and per-endpoint hot-path I/O budget contract (red-first TDD, zero deleted/skipped/weakened tests, coverage >= 85% bundle and per-module, OAuth2 JWT + mTLS + RBAC via single validated config loader, zero filesystem scans, zero N+1 or in-loop queries on hot paths, explicit per-endpoint budgets for storage ops `<= 1`, zero external network calls, and latency `<= 400 ms` across 500 evaluations).
  - `DEBT-OPF-E43C7690`: Every card acceptance criterion is verified in executable Gherkin and automated tests — risk indicator recording & audit event (`@happy`), high-risk hold for step-up authentication (`@high-risk @step-up`) and compliance review without silent settlement (`@high-risk @compliance-review @rbac`), fail-closed input validation (`@negative`), idempotency (`@idempotency`), and hot-path I/O budget (`AmlFraudMonitoringIoBudgetTest`).

## 1. BIAN Service Domain & Real-Time Risk Monitoring Architecture

Implemented inside `identity-access/party-data-service` under BIAN **Fraud Evaluation & Financial Crime Compliance** single-domain ownership and pure Java 25 hexagonal boundaries:

1. **Pure Java 25 Domain Model** (`com.xbank.opf.party.domain.model` / `com.xbank.opf.party.domain.port.out` — zero Spring/Jakarta/Persistence imports):
   - `TppRiskIndicators`: validates mandatory TPP risk signals (`deviceFingerprint`, `psuIpAddress`, ISO-3166 alpha-2 `geoLocationCountry`, `channel` in `MOBILE_APP|WEB|API_AGENT`, `tppRiskScore` in `0..100`, `velocityAnomaly`, `newBeneficiary`, `highRiskJurisdiction`, `accountTakeoverSuspected`, `sanctionsWatchlistHit`, `customerSessionAgeSeconds >= 0`).
   - `AmlFraudDecisionState`: explicit BIAN Control Record lifecycle states `EVALUATED_ALLOW`, `HELD_STEP_UP_AUTH`, `HELD_COMPLIANCE_REVIEW`, `CLEARED_AFTER_RESPONSE`, and `BLOCKED_REJECTED`. Held payments enforce `settlementPermitted == false` so high-risk payments are never settled silently.
   - `AmlFraudAuditEvent`: immutable **SHA-256 hash-chained** compliance audit record rooted at 64-zero `GENESIS_HASH`, hashing sensitive `deviceFingerprint` and `psuIpAddress` values into 16-char SHA-256 prefixes to prevent raw PII/device leakage in audit trails.
   - `AmlFraudPolicyThresholds`, `PaymentRiskEvaluationCommand`, `AmlFraudAssessmentDecision`, `AmlFraudResponseAction`, and `AmlFraudMonitoringException`.
2. **Real-Time Hot-Path Evaluation & Atomic Single-Op Persistence**:
   - `AmlFraudMonitoringPort` / `InMemoryAmlFraudMonitoringAdapter`: performs atomic client-scoped idempotency lookup, payload fingerprint conflict detection (`409 IDEMPOTENCY_PAYLOAD_CONFLICT`), decision persistence, and SHA-256 hash-chained audit appending in a single O(1) hot-path storage operation (`X-Hot-Path-Io-Ops: 1`, zero N+1 queries, zero filesystem scans).
   - `AmlFraudMonitoringService`: scores TPP indicators deterministically, routes critical indicators (`sanctionsWatchlistHit`, `accountTakeoverSuspected`, `highRiskJurisdiction`, or `score >= 80`) to `HELD_COMPLIANCE_REVIEW`, routes elevated/velocity indicators (`score >= 50` or `velocityAnomaly`) to `HELD_STEP_UP_AUTH`, and enforces explicit legal response transitions (`COMPLETE_STEP_UP`, `APPROVE_REVIEW`, `BLOCK_PAYMENT`), rejecting illegal transitions fail-closed (`409 ILLEGAL_RISK_DECISION_TRANSITION`).
3. **RBAC & Single Validated Config Loader**:
   - `PartyModuleProperties.AmlFraud` (`@Validated @ConfigurationProperties(prefix = "opf")`) + `PartyCapacityConfig` + `application.yml` externalize kill switch (`OPF_AML_FRAUD_ENABLED`), risk thresholds, high-value AED threshold, hot-path I/O cap, buffer limits, and allowed compliance operator identity types.
   - `ApiSecurityConfig` restricts `POST /open-banking/v3.1/pisp/risk-assessments` to authenticated `TPP` clients with `SCOPE_openfinance:payments`, and restricts `POST /internal/sca/aml-fraud/assessments/{assessmentId}/respond`, `GET /internal/sca/aml-fraud/assessments/{assessmentId}/audit-trail`, and `GET /portal/aml-fraud/audit-trail/{assessmentId}` strictly to `INTERNAL_OPERATOR` with `SCOPE_internal:aml.review` (`TPP`, `CUSTOMER`, `AGENT_FTE`, and wrong-scope tokens fail closed with `403 Forbidden`).

## 2. Twelve-Factor App Compliance Table

| Factor | Status (PASS/FAIL/N-A) | Evidence (file, command, or test id) |
|---|---|---|
| I. Codebase | PASS | Single deployable module `identity-access/party-data-service`; zero environment-specific branches. |
| II. Dependencies | PASS | Locked Maven POM on Java 25 LTS & Spring Boot `4.2.1`; `validate_java_lts_boot4.py` and `maven-enforcer-plugin` PASS. |
| III. Config | PASS | All AML/fraud thresholds, I/O caps, buffer bounds, and kill switch externalized via env placeholders (`OPF_AML_FRAUD_*`) in `application.yml` and bound via `@Validated PartyModuleProperties`. |
| IV. Backing services | PASS | MongoDB & OTLP endpoints bound via `${MONGODB_URI}` and `${OTEL_EXPORTER_OTLP_ENDPOINT}`; `validate_service_capacity_12factor.py` PASS. |
| V. Build, release, run | PASS | Immutable Maven artifact verified via `mvn verify`; zero runtime compilation or install steps. |
| VI. Processes | PASS | Stateless REST controllers (`SessionCreationPolicy.STATELESS`); bounded assessment and audit stores behind `AmlFraudMonitoringPort`. |
| VII. Port binding | PASS | Bound via `server.port: ${SERVER_PORT:8081}` with framework forwarded-header strategy. |
| VIII. Concurrency | PASS | Java 25 virtual threads enabled (`spring.threads.virtual.enabled: true`) with synchronized atomic hot-path persistence and bounded capacity controls. |
| IX. Disposability | PASS | `server.shutdown: graceful`, `${SHUTDOWN_TIMEOUT:30s}`, client-scoped `Idempotency-Key` replay protection, and feature kill switch (`OPF_AML_FRAUD_ENABLED`). |
| X. Dev/prod parity | PASS | Identical `ApiSecurityConfig` OAuth2 JWT + mTLS thumbprint filter chain across BDD, WebMvc, and runtime profiles. |
| XI. Logs | PASS | Structured stdout console logging pattern with W3C `traceId`/`spanId`; zero raw `System.out`/`System.err` or file appenders (`AmlFraudMonitoringIoBudgetTest`). |
| XII. Admin processes | PASS | No ad-hoc mutation endpoints or manual SSH steps; deterministic CI validators (`scripts/validate_*.py`). |

## 3. TDD, Coverage & I/O Budget Verification

- **RED Commit**: `42a3f3a` (`features/backlog/opf_73.feature`, `Opf73AmlFraudRiskHooksCucumberRunnerTest`, `Opf73AmlFraudRiskHooksStepDefinitions`, `AmlFraudMonitoringServiceTest`, `AmlFraudMonitoringControllerWebMvcTest`, `AmlFraudMonitoringIoBudgetTest`) verified failing before GREEN implementation.
- **Test Execution (`identity-access/party-data-service`)**: `252` tests run, `0` failures, `0` errors, `0` skipped (including `OpfGherkinAcceptanceLockedTest`).
- **JaCoCo Coverage**:
  - Module Bundle: **`LINE = 4785/5214 (91.77%)`**, **`INSTRUCTION = 24187/26503 (91.26%)`** (exceeds `>= 85%` global and `>= 86%` module gates).
  - `InMemoryAmlFraudMonitoringAdapter`: `97.65%` LINE (`83/85`), `97.81%` INSTRUCTION (`402/411`).
  - `TppRiskIndicators`: `95.24%` LINE (`20/21`), `96.49%` INSTRUCTION (`110/114`).
  - `PaymentRiskEvaluationCommand`: `93.94%` LINE (`31/33`), `92.99%` INSTRUCTION (`146/157`).
  - `AmlFraudAuditEvent`: `92.86%` LINE (`39/42`), `92.65%` INSTRUCTION (`252/272`).
  - `AmlFraudMonitoringService`: `88.80%` LINE (`111/125`), `87.14%` INSTRUCTION (`454/521`).
  - `AmlFraudMonitoringController`: `87.88%` LINE (`58/66`), `88.85%` INSTRUCTION (`263/296`).
  - `AmlFraudDecisionState`, `AmlFraudMonitoringException`, `AmlFraudResponseAction`, `AmlFraudAssessmentDecision`: `100.00%` LINE.
- **I/O Budget & Policy Gates**:
  - `AmlFraudMonitoringIoBudgetTest`: `500` real-time payment risk evaluations execute exactly `500` atomic storage ops (`<= 1` per call, `0` N+1 queries, `0` filesystem scans, `<= 400 ms` total) with `100%` hash-chain audit integrity verified.
  - `verify_cumulative_manifest.py` (`MVP-3.manifest`), `validate_openapi.py` (`paths=49, operations=56, refs=129`), `validate_module_boundaries.py`, `validate_service_capacity_12factor.py`, and all repository DevSecOps validators: **PASS**.
