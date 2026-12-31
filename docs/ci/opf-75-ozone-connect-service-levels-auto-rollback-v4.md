# OPF-75 UAE Open Finance v2.1 Ozone Connect Service Levels, Data-Quality Monitoring & Automatic Staged-Rollout Rollback Evidence

- **Card**: `OPF-75` (`[UAE-OF] Service levels, availability, response time and data-quality monitoring for Ozone Connect`)
- **Use Case / Feature**: `UC-OPF-BACKLOG` / `OPF-FS-BACKLOG` / `OPF-F-75`
- **Gherkin Specification**: [opf_75.feature](../../features/backlog/opf_75.feature) (`@OPF-75 @UC-OPF-BACKLOG @OPF-FS-BACKLOG @OPF-F-75 @kaneo-backlog @mvp3`)
- **OpenAPI 3.1 Contract**: [opf-agentive-platform-v4-api-contract-v0.1.0-openapi-3.1.yaml](../api/opf-agentive-platform-v4-api-contract-v0.1.0-openapi-3.1.yaml)
- **Owner**: Open Finance Reliability, Production Release & Ozone Connect Architecture Lead

## 1. BIAN Service Domain & Scale Testing Layer 3 Mapping

Implemented inside `identity-access/party-data-service` following BIAN **IT Systems Operations & Production Release** single-domain ownership, pure Java 25 hexagonal boundaries, and Layer 3 staged rollout automatic rollback:

1. **Pure Java 25 Domain Model** (`com.xbank.opf.party.domain.model` / `com.xbank.opf.party.domain.port.out` — zero Spring/Jakarta/Persistence imports):
   - `OzoneServiceLevelPolicy`: published UAE Open Finance v2.1 targets (`minAvailabilityPct=99.50`, `maxP95ResponseTimeMs=750`, `maxErrorRatePct=0.50`, `minDataQualityPct=99.90`), validated fail-closed (`400 INVALID_OZONE_SLO_POLICY`).
   - `OzoneTrafficSample` & `OzoneTrafficSource`: captures both `SYNTHETIC` and `LIVE` Ozone Connect endpoint telemetry across `CONNECTIVITY`, `ACCOUNTS_AISP`, `PAYMENTS_PISP_VRP`, `CONSENT_AND_EVENTS`, and `VALUE_ADDED` families. Per UAE-OF v2.1 LFI availability rules, `4xx` client errors do not penalize LFI availability (`statusCode < 500`), whereas `5xx` responses count as LFI downtime and server errors.
   - `RolloutStageState` & `ReleaseRolloutControlRecord`: explicit Control Record state machine (`STABLE_IDLE -> STAGE_1_PCT -> STAGE_10_PCT -> STAGE_100_PCT -> STABLE_IDLE`, with emergency transition from any active release stage to `ROLLED_BACK` and `featureFlagEnabled=false`).
   - `OzoneEndpointSloSummary`, `OzoneSloAlert`, `OzoneSloEvaluationReport`, `OzoneSampleIngestionReceipt`, and `OzoneSloException`.
2. **Automatic Staged-Rollout Rollback & Zero Hot-Path Queries**:
   - `OzoneSloMonitoringPort` / `InMemoryOzoneSloMonitoringAdapter`: records samples idempotently by `sampleId` with **zero storage read queries on the hot path** (`hotPathQueryCount == 0`, surfaced via `X-Hot-Path-Queries: 0`) and bounded capacity (`opf.ozone-slo.max-samples`, `opf.ozone-slo.max-alerts`).
   - `OzoneServiceLevelMonitorService`: evaluates availability %, nearest-rank p95 latency, server error rate %, and data-quality pass rate % in a single bounded snapshot read (`snapshotReadQueryCount == 1`, zero N+1 queries). Upon detecting any SLO breach, raises an idempotent `CRITICAL` `OzoneSloAlert` and, if a release is active (`STAGE_1_PCT`, `STAGE_10_PCT`, or `STAGE_100_PCT`), automatically disables the release feature flag and rolls the Control Record back to `ROLLED_BACK`.
3. **RBAC & Single Validated Config Loader**:
   - `PartyModuleProperties.OzoneSlo` (`@Validated @ConfigurationProperties(prefix = "opf")`) + `PartyCapacityConfig` + `application.yml` externalize kill switch (`OPF_OZONE_SLO_ENABLED`), buffer caps, and all four UAE-OF v2.1 SLO thresholds.
   - `ApiSecurityConfig` protects `POST /internal/sca/ozone-slo/samples` with `SCOPE_internal:slo.write` and internal identity types, and restricts `POST /internal/sca/ozone-slo/releases/stage`, `GET /portal/ozone-slo/report`, and `GET /internal/sca/ozone-slo/report` strictly to `INTERNAL_OPERATOR` with `SCOPE_internal:slo.read` (`TPP`, `CUSTOMER`, `AGENT_FTE`, and wrong-scope tokens fail closed with `403 Forbidden`).

## 2. Twelve-Factor App Compliance Table

| Factor | Status (PASS/FAIL/N-A) | Evidence (file, command, or test id) |
|---|---|---|
| I. Codebase | PASS | Single deployable module `identity-access/party-data-service`; zero environment-specific branches. |
| II. Dependencies | PASS | Locked Maven POM on Java 25 LTS & Spring Boot `4.2.1`; `validate_java_lts_boot4.py` and `maven-enforcer-plugin` PASS. |
| III. Config | PASS | All Ozone SLO targets, buffer limits, and kill switch externalized via env placeholders (`OPF_OZONE_SLO_*`) in `application.yml` and bound via `@Validated PartyModuleProperties`. |
| IV. Backing services | PASS | MongoDB & OTLP endpoints bound via `${MONGODB_URI}` and `${OTEL_EXPORTER_OTLP_ENDPOINT}`; `validate_service_capacity_12factor.py` PASS. |
| V. Build, release, run | PASS | Immutable Maven build verified via `mvn verify`; zero runtime compilation or install steps. |
| VI. Processes | PASS | Stateless REST controllers (`SessionCreationPolicy.STATELESS`); bounded telemetry/alert buffers behind `OzoneSloMonitoringPort`. |
| VII. Port binding | PASS | Bound via `server.port: ${SERVER_PORT:8081}` with framework forwarded-header strategy. |
| VIII. Concurrency | PASS | Java 25 virtual threads enabled (`spring.threads.virtual.enabled: true`) and bounded Tomcat/buffer capacity controls. |
| IX. Disposability | PASS | `server.shutdown: graceful`, `${SHUTDOWN_TIMEOUT:30s}`, idempotent `sampleId`/`Idempotency-Key` handling, and automatic staged-rollout rollback. |
| X. Dev/prod parity | PASS | Identical `ApiSecurityConfig` OAuth2 JWT + mTLS thumbprint filter chain across BDD, WebMvc, and runtime profiles. |
| XI. Logs | PASS | Structured stdout console logging pattern with W3C `traceId`/`spanId`; zero raw `System.out`/`System.err` or file appenders (`OzoneServiceLevelIoBudgetTest`). |
| XII. Admin processes | PASS | No ad-hoc shell/SSH operations; deterministic CI validators (`scripts/validate_*.py`). |

## 3. TDD, Coverage & I/O Budget Verification

- **RED Commit**: `a179b62` (`features/backlog/opf_75.feature`, `Opf75OzoneConnectSloCucumberRunnerTest`, `Opf75OzoneConnectSloStepDefinitions`, `OzoneServiceLevelMonitorServiceTest`, `OzoneServiceLevelControllerWebMvcTest`, `OzoneServiceLevelIoBudgetTest`) verified failing before GREEN implementation.
- **Test Execution (`identity-access/party-data-service`)**: `250` tests run, `0` failures, `0` errors, `0` skipped.
- **JaCoCo Coverage**:
  - Module Bundle: **`LINE = 4708/5127 (91.83%)`**, **`INSTRUCTION = 23696/25990 (91.17%)`** (exceeds `>= 85%` global and `>= 86%` module gates).
  - `InMemoryOzoneSloMonitoringAdapter`: `97.22%` LINE (`35/36`), `97.31%` INSTRUCTION (`181/186`).
  - `OzoneServiceLevelMonitorService`: `93.75%` LINE (`150/160`), `92.55%` INSTRUCTION (`683/738`).
  - Pure domain records & enums (`OzoneServiceLevelPolicy`, `OzoneSloException`, `OzoneSloAlert`, `OzoneSloEvaluationReport`, `OzoneEndpointSloSummary`, `OzoneSampleIngestionReceipt`, `OzoneTrafficSource`, `ReleaseRolloutControlRecord`): `100.00%` LINE (`OzoneEndpointGroup` `95.65%`, `OzoneTrafficSample` `94.44%`).
- **I/O Budget & Policy Gates**:
  - `OzoneServiceLevelIoBudgetTest`: `600` synthetic + live sample ingestions execute `0` hot-path queries (`<= 250 ms`); SLO evaluation executes `1` bounded snapshot read (`<= 250 ms`, zero N+1, zero filesystem scans).
  - `verify_cumulative_manifest.py` (`MVP-3.manifest`), `validate_openapi.py` (`paths=49, operations=56, refs=130`), `validate_module_boundaries.py`, `validate_service_capacity_12factor.py`, and all repository DevSecOps validators: **PASS**.
