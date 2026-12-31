# OPF-74 UAE Open Finance v2.1 API Usage Metering, Commercial Pricing & TPP Reporting Evidence

- **Card**: `OPF-74` (`[UAE-OF] API usage metering, pricing model and TPP reporting`)
- **Use Case / Feature**: `UC-OPF-BACKLOG` / `OPF-FS-BACKLOG` / `OPF-F-74`
- **Gherkin Specification**: [opf_74.feature](../../features/backlog/opf_74.feature) (`@OPF-74 @UC-OPF-BACKLOG @OPF-FS-BACKLOG @OPF-F-74 @kaneo-backlog @mvp3`)
- **OpenAPI 3.1 Contract**: [opf-agentive-platform-v4-api-contract-v0.1.0-openapi-3.1.yaml](../api/opf-agentive-platform-v4-api-contract-v0.1.0-openapi-3.1.yaml)
- **Owner**: Open Finance Platform & Commercial Metering Architecture Lead

## 1. BIAN Service Domain & Hexagonal Architecture Mapping

Implemented inside `identity-access/party-data-service` following BIAN **Channel Activity Analysis & Party Billing** single-domain ownership and pure Java 25 hexagonal boundaries:

1. **Pure Java 25 Domain Model** (`com.xbank.opf.party.domain.model` / `com.xbank.opf.party.domain.port.out` — zero Spring/Jakarta/Persistence imports):
   - `MeteringRecordState`: explicit Control Record lifecycle states `QUEUED -> AGGREGATED -> BOOKED`.
   - `MeteringCallOutcome`: deterministic HTTP status normalization (`200..399 -> SUCCESS`, `400..499 -> CLIENT_ERROR`, `500..599 -> SERVER_ERROR`), failing closed (`400 INVALID_METERING_EVENT`) on invalid codes.
   - `EndpointPricingCategory` & `PricingSchedule`: UAE Open Finance v2.1 commercial fee model in `AED` (`HALF_EVEN` bankers' rounding) across `DATA_SHARING_AISP` (`0.0500 AED`), `SERVICE_INITIATION_PISP_VRP` (`0.2500 AED`), `VALUE_ADDED_INSURANCE_FX` (`0.5000 AED`), `TRUST_AND_CONNECTIVITY` (`0.0000 AED`), and monthly API Hub access fee (`500.00 AED` per active TPP). Only `SUCCESS` completions incur variable usage fees; `4xx` and `5xx` outcomes are metered per TPP/endpoint/outcome with zero variable charge.
   - `ApiCallUsageEvent`, `MeteringIngestionReceipt`, `EndpointUsageFeeLine`, `TppBillingSummary`, `TppUsageBillingReport`, and `ApiUsageMeteringException`.
2. **Asynchronous Aggregation & Zero Hot-Path Queries**:
   - `ApiUsageMeteringPort` / `InMemoryAsyncApiUsageMeteringAdapter`: buffers completed API call events in a bounded non-blocking queue (`opf.metering.max-queue-depth`, default `5000`) with atomic idempotency deduplication by `eventId` and **zero storage queries on the hot path** (`hotPathQueryCount == 0`, surfaced via `X-Hot-Path-Queries: 0`).
   - `ApiUsageMeteringService`: triggers non-blocking Java 25 virtual-thread background draining (`opf-74-metering-drain`) into per-`(billingPeriod, tppId, endpoint)` `LongAdder` rollups and performs a single bounded snapshot read (`reportReadQueryCount == 1`, zero N+1 queries) when booking a billing period report.
3. **RBAC & Single Validated Config Loader**:
   - `PartyModuleProperties.Metering` (`@Validated @ConfigurationProperties(prefix = "opf")`) + `PartyCapacityConfig` + `application.yml` externalize kill switch (`OPF_METERING_ENABLED`), queue/report bounds, AED fee rates, and allowed operator identity types.
   - `ApiSecurityConfig` protects `POST /internal/sca/metering/calls` with `SCOPE_internal:metering.write` and internal identity types, and restricts `GET /portal/metering/reports` and `GET /internal/sca/metering/reports` strictly to `INTERNAL_OPERATOR` with `SCOPE_internal:metering.read` (`TPP`, `CUSTOMER`, `AGENT_FTE`, and wrong-scope tokens fail closed with `403 Forbidden`).

## 2. Twelve-Factor App Compliance Table

| Factor | Status (PASS/FAIL/N-A) | Evidence (file, command, or test id) |
|---|---|---|
| I. Codebase | PASS | Single deployable module `identity-access/party-data-service`; zero environment-specific code branches. |
| II. Dependencies | PASS | Locked Maven POM on Java 25 LTS & Spring Boot `4.2.1`; `validate_java_lts_boot4.py` and `maven-enforcer-plugin` PASS. |
| III. Config | PASS | All metering rates, bounds, and kill switch externalized via env placeholders (`OPF_METERING_*`) in `application.yml` and bound through `@Validated PartyModuleProperties`. |
| IV. Backing services | PASS | MongoDB & OTLP endpoints bound via `${MONGODB_URI}` and `${OTEL_EXPORTER_OTLP_ENDPOINT}`; `validate_service_capacity_12factor.py` PASS. |
| V. Build, release, run | PASS | Immutable Maven artifact verified via `mvn verify`; zero runtime build steps. |
| VI. Processes | PASS | Stateless REST controllers (`SessionCreationPolicy.STATELESS`); bounded async aggregation buffer behind `ApiUsageMeteringPort`. |
| VII. Port binding | PASS | Bound via `server.port: ${SERVER_PORT:8081}` with framework forwarded-header strategy. |
| VIII. Concurrency | PASS | Java 25 virtual threads enabled (`spring.threads.virtual.enabled: true`) and bounded Tomcat/queue capacity controls. |
| IX. Disposability | PASS | `server.shutdown: graceful`, `${SHUTDOWN_TIMEOUT:30s}`, idempotent `eventId` ingestion, and feature kill switch (`OPF_METERING_ENABLED`). |
| X. Dev/prod parity | PASS | Identical `ApiSecurityConfig` OAuth2 JWT + mTLS thumbprint filter chain across BDD, WebMvc, and runtime profiles. |
| XI. Logs | PASS | Structured stdout console logging pattern with W3C `traceId`/`spanId`; zero raw `System.out`/`System.err` or file appenders (`ApiUsageMeteringIoBudgetTest`). |
| XII. Admin processes | PASS | No ad-hoc mutation endpoints or out-of-band scripts; deterministic CI validators (`scripts/validate_*.py`). |

## 3. TDD, Coverage & I/O Budget Verification

- **RED Commit**: `3ca0aae` (`features/backlog/opf_74.feature`, `Opf74ApiUsageMeteringCucumberRunnerTest`, `Opf74ApiUsageMeteringStepDefinitions`, `ApiUsageMeteringServiceTest`, `ApiUsageMeteringControllerWebMvcTest`, `ApiUsageMeteringIoBudgetTest`) verified failing before GREEN implementation.
- **Test Execution (`identity-access/party-data-service`)**: `251` tests run, `0` failures, `0` errors, `0` skipped.
- **JaCoCo Coverage**:
  - Module Bundle: **`LINE = 4670/5074 (92.04%)`**, **`INSTRUCTION = 23423/25630 (91.39%)`** (exceeds `>= 85%` global and `>= 86%` module gates).
  - `InMemoryAsyncApiUsageMeteringAdapter`: `100.00%` LINE (`55/55`), `100.00%` INSTRUCTION (`254/254`).
  - `ApiUsageMeteringService`: `96.51%` LINE (`83/86`), `95.50%` INSTRUCTION (`361/378`).
  - Pure domain records & enums (`ApiCallUsageEvent`, `PricingSchedule`, `MeteringCallOutcome`, `MeteringRecordState`, `ApiUsageMeteringException`, `MeteringIngestionReceipt`, `EndpointUsageFeeLine`, `TppBillingSummary`, `TppUsageBillingReport`): `100.00%` LINE.
- **I/O Budget & Policy Gates**:
  - `ApiUsageMeteringIoBudgetTest`: `500` hot-path completions execute `0` storage queries (`<= 250 ms`); 10-TPP report executes `1` bounded rollup read (`<= 250 ms`, zero N+1, zero filesystem scans).
  - `verify_cumulative_manifest.py` (`MVP-3.manifest`), `validate_openapi.py` (`paths=48, operations=55, refs=126`), `validate_module_boundaries.py`, `validate_service_capacity_12factor.py`, and all repository DevSecOps validators: **PASS**.
