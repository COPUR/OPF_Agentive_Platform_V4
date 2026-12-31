# OPF-76 UAE Open Finance v2.1 Multi-Segment LFI Support (Retail, SME & Corporate API Hub Tenants) Evidence

- **Card**: `OPF-76` (`[UAE-OF] Multi-segment LFI support (retail, SME and corporate API Hub tenants)`)
- **Use Case / Feature**: `UC-OPF-BACKLOG` / `OPF-FS-BACKLOG` / `OPF-F-76`
- **Gherkin Specification**: [opf_76.feature](../../features/backlog/opf_76.feature) (`@OPF-76 @UC-OPF-BACKLOG @OPF-FS-BACKLOG @OPF-F-76 @kaneo-backlog @mvp3`)
- **OpenAPI 3.1 Contract**: [opf-agentive-platform-v4-api-contract-v0.1.0-openapi-3.1.yaml](../api/opf-agentive-platform-v4-api-contract-v0.1.0-openapi-3.1.yaml)
- **Owner**: Open Finance Directory, Party Routing & Multi-Tenant Architecture Lead

## 1. BIAN Service Domain & Multi-Segment Architecture Mapping

Implemented inside `identity-access/party-data-service` under BIAN **Party Routing Profile & Customer Access Entitlement** single-domain ownership and pure Java 25 hexagonal boundaries:

1. **Pure Java 25 Domain Model** (`com.xbank.opf.party.domain.model` / `com.xbank.opf.party.domain.port.out` — zero Spring/Jakarta/Persistence imports):
   - `LfiCustomerSegment`: explicit UAE Open Finance v2.1 API Hub customer segments (`RETAIL`, `SME`, `CORPORATE`), failing closed (`400 INVALID_MULTI_SEGMENT_REQUEST`) on unknown segments.
   - `LfiSegmentTenant`: immutable API Hub tenant routing profile binding `(lfiCode, tenantId, segment)` to HTTPS `apiHubBaseUri`, Confirmation of Payee (`copEndpointUri`), and AISP (`accountsEndpointUri`) endpoints.
   - `SegmentedBankAccount` & `SegmentBoundConsent` (`SegmentConsentState`: `AUTHORISED`, `REVOKED`): enforce ISO IBAN validation and explicit single-segment consent entitlement.
   - `TenantDiscoveryResult` (`TenantDiscoveryStrategy`: `DIRECT_SEGMENT_MATCH`, `MULTI_TENANT_FALLBACK_SCAN`), `SegmentedAccountsQueryResult`, `TenantRegistrationReceipt`, and `MultiSegmentLfiException`.
2. **Single-Query Multi-Tenant Discovery & Strict Segment Isolation**:
   - `MultiSegmentLfiPort` / `InMemoryMultiSegmentLfiAdapter`: resolves all active segment tenants of an LFI together with indexed IBAN membership in **1 atomic bulk directory snapshot read** (`hotPathQueryCount == 1`, surfaced via `X-Hot-Path-Queries: 1`, zero N+1 queries across tenants).
   - `MultiSegmentLfiService`:
     - When `segmentHint` matches the target account's segment, routes directly (`DIRECT_SEGMENT_MATCH`).
     - When `segmentHint` is omitted (e.g., Confirmation of Payee IBAN discovery) or points to a different segment tenant, evaluates the bank's active segment tenants deterministically in canonical `RETAIL -> SME -> CORPORATE` order (`MULTI_TENANT_FALLBACK_SCAN`) from the single bulk snapshot and selects the exact owning tenant.
     - Enforces strict segment-bound consent isolation: `queryAuthorisedSegmentAccounts` validates TPP client binding, active/unexpired `AUTHORISED` state, rejects cross-segment override attempts (`403 CROSS_SEGMENT_ACCESS_DENIED`), and reads strictly from the `(lfiCode, tenantId, authorisedSegment, psuId)` partition so accounts from other segments of the same PSU are never leaked.
3. **RBAC & Single Validated Config Loader**:
   - `PartyModuleProperties.MultiSegment` (`@Validated @ConfigurationProperties(prefix = "opf")`) + `PartyCapacityConfig` + `application.yml` externalize kill switch (`OPF_MULTI_SEGMENT_ENABLED`), tenant/account/consent capacity bounds, page size, consent TTL, and allowed operator identity types.
   - `ApiSecurityConfig` restricts `/internal/sca/multi-segment/**` strictly to `INTERNAL_OPERATOR` with `SCOPE_internal:tenant.manage` (`TPP`, `CUSTOMER`, `AGENT_FTE` refused `403 Forbidden`), and protects `GET /open-banking/v3.1/discovery/tenants` and `GET /open-banking/v3.1/multi-segment/consents/{consentId}/accounts` under `openFinanceAispManager` (`TPP`, `SCOPE_openfinance:accounts.read`).

## 2. Twelve-Factor App Compliance Table

| Factor | Status (PASS/FAIL/N-A) | Evidence (file, command, or test id) |
|---|---|---|
| I. Codebase | PASS | Single deployable module `identity-access/party-data-service`; zero environment-specific branches. |
| II. Dependencies | PASS | Locked Maven POM on Java 25 LTS & Spring Boot `4.2.1`; `validate_java_lts_boot4.py` and `maven-enforcer-plugin` PASS. |
| III. Config | PASS | All multi-segment limits, consent TTL, and kill switch externalized via env placeholders (`OPF_MULTI_SEGMENT_*`) in `application.yml` and bound via `@Validated PartyModuleProperties`. |
| IV. Backing services | PASS | MongoDB & OTLP endpoints bound via `${MONGODB_URI}` and `${OTEL_EXPORTER_OTLP_ENDPOINT}`; `validate_service_capacity_12factor.py` PASS. |
| V. Build, release, run | PASS | Immutable Maven artifact verified via `mvn verify`; zero runtime compilation or install steps. |
| VI. Processes | PASS | Stateless REST controllers (`SessionCreationPolicy.STATELESS`); bounded tenant/account/consent stores behind `MultiSegmentLfiPort`. |
| VII. Port binding | PASS | Bound via `server.port: ${SERVER_PORT:8081}` with framework forwarded-header strategy. |
| VIII. Concurrency | PASS | Java 25 virtual threads enabled (`spring.threads.virtual.enabled: true`) with thread-safe indexed lookup partitions. |
| IX. Disposability | PASS | `server.shutdown: graceful`, `${SHUTDOWN_TIMEOUT:30s}`, idempotent `Idempotency-Key` tenant/consent creation, and kill switch (`OPF_MULTI_SEGMENT_ENABLED`). |
| X. Dev/prod parity | PASS | Identical `ApiSecurityConfig` OAuth2 JWT + mTLS thumbprint filter chain across BDD, WebMvc, and runtime profiles. |
| XI. Logs | PASS | Structured stdout console logging pattern with W3C `traceId`/`spanId`; zero raw `System.out`/`System.err` or file appenders (`MultiSegmentLfiIoBudgetTest`). |
| XII. Admin processes | PASS | No ad-hoc shell/SSH operations; deterministic CI validators (`scripts/validate_*.py`). |

## 3. TDD, Coverage & I/O Budget Verification

- **RED Commit**: `9afa4e1` (`features/backlog/opf_76.feature`, `Opf76MultiSegmentLfiCucumberRunnerTest`, `Opf76MultiSegmentLfiStepDefinitions`, `MultiSegmentLfiServiceTest`, `MultiSegmentLfiControllerWebMvcTest`, `MultiSegmentLfiIoBudgetTest`) verified failing before GREEN implementation.
- **Test Execution (`identity-access/party-data-service`)**: `249` tests run, `0` failures, `0` errors, `0` skipped (including `OpfGherkinAcceptanceLockedTest`).
- **JaCoCo Coverage**:
  - Module Bundle: **`LINE = 4727/5160 (91.61%)`**, **`INSTRUCTION = 23734/26118 (90.87%)`** (exceeds `>= 85%` global and `>= 86%` module gates).
  - `MultiSegmentLfiService`: `91.80%` LINE (`112/122`), `87.74%` INSTRUCTION (`465/530`).
  - `InMemoryMultiSegmentLfiAdapter`: `91.25%` LINE (`73/80`), `91.39%` INSTRUCTION (`435/476`).
  - `MultiSegmentLfiController`: `90.14%` LINE (`64/71`).
  - Pure domain records & enums (`SegmentedAccountsQueryResult`, `TenantRegistrationReceipt`, `SegmentConsentState`, `TenantDiscoveryResult`, `TenantDiscoveryStrategy`): `100.00%` LINE (`MultiSegmentLfiException` `91.67%`, `LfiCustomerSegment` `88.89%`, `SegmentedBankAccount` `86.36%`).
- **I/O Budget & Policy Gates**:
  - `MultiSegmentLfiIoBudgetTest`: `300` multi-tenant discoveries across 3 active segment tenants + `1` segmented account query execute `301` hot-path reads (`1` per call, `0` N+1 queries, `0` filesystem scans, `<= 300 ms`).
  - `verify_cumulative_manifest.py` (`MVP-3.manifest`), `validate_openapi.py` (`paths=50, operations=57, refs=131`), `validate_module_boundaries.py`, `validate_service_capacity_12factor.py`, and all repository DevSecOps validators: **PASS**.
