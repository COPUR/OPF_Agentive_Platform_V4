# OPF-141: [UAE-OF] Ozone Connect Mandatory API Hub Egress IP Allowlist & Pen-Test Security Validation

- **Card:** `OPF-141` (`UC-OPF-BACKLOG` / `OPF-FS-BACKLOG` / `OPF-F-141`, TaskId `rqhxx2xp3ln1tzucs3g9j553`, Band `S3`, RoutingTier `T1`)
- **Inventory ID:** `OF-OC-IP-ALLOWLIST`
- **Source Standard:** Nebras Open Finance Standards (28 Dec 2026 update, API Hub `v2.1` and `v2.2-rc2`, commit `8e9578e588b8188f4dbeba29dba0fce8daa6eb47`)
- **Gherkin Specification:** [`features/backlog/opf_141.feature`](../../features/backlog/opf_141.feature)
- **ADR:** [`docs/architecture_decisions/adr-0016-ozone-connect-api-hub-ip-allowlist-v4.md`](../architecture_decisions/adr-0016-ozone-connect-api-hub-ip-allowlist-v4.md)
- **Functional Size (COSMIC / ISO 19761):** `8 CFP` (`2 E + 3 R + 1 W + 2 X`; `FP1` Card intake and specification `3 CFP`, `FP2` Change implementation and verification `5 CFP`; `3 SP`)

---

## 1. AIDLC & BDAT Phase Traceability

### Inception
- **I1 Intention:** Enforce mandatory Nebras API Hub egress IP allowlisting (`20.233.146.165` pre-production, `20.233.220.125` production) in front of the OPF Ozone Connect Base URL, block `X-Forwarded-For` spoofing and direct-to-origin bypass, add API Hub C4 identity pinning, and provide an idempotent Security Validation pen-test harness for tests 1–4 inside the OPF family boundary (`identity-access/party-data-service` + declarative gateway/mesh policies).
- **I2 Requirements & Vision:** Every external connection to the Ozone Connect Base URL must originate from the environment's published API Hub egress IP in addition to inbound mTLS and FAPI 2.0 auth; non-allowlisted callers are blocked even with a valid Trust Framework certificate.
- **I3 Business Architecture (BDAT Business View):** Protects regulated LFI Open Finance capabilities (`UC-OPF-BACKLOG` / `OPF-F-141`: AISP, PISP, VRP, Bulk, Insurance, FX, Webhooks, Trust Framework DCR) under CBUAE / Nebras Trust Framework onboarding and production certification.
- **I4 Data Architecture (BDAT Data View):** Pure Java 25 immutable records (`OzoneConnectAllowlistPolicy`, `OzoneConnectAccessContext`, `OzoneConnectAccessDecision`, `OzoneConnectAllowlistAuditRecord`, `OzoneConnectSecurityValidationRequest`, `OzoneConnectSecurityValidationReport`) with SHA-256 hash-chained tamper-evident audit entries (`GENESIS_HASH` root) and SHA-256 idempotency payload fingerprinting. Zero PII or raw credentials stored.
- **I5 Application Architecture (BDAT Application View):** Hexagonal domain & application slice (`EvaluateOzoneConnectNetworkPolicyUseCase` / `OzoneConnectNetworkPolicyService`), Spring Security pre-auth `OzoneConnectIpAllowlistFilter`, and OpenAPI 3.1 endpoints (`GET /ozone-connect/v1/connectivity-check`, `POST /internal/sca/ozone-connect/security-validation`, `GET /internal/sca/ozone-connect/audit-trail`).
- **I6 Technology Architecture (BDAT Technology View):** Java 25 LTS (`--release 25`), Spring Boot `4.2.1`, Kong `ip-restriction` (`infrastructure/sandbox/kong/kong.yml`), Istio Ingress `AuthorizationPolicy` (`remoteIpBlocks` in `infrastructure/openshift/05-mtls-mesh-policy.yaml`), Kubernetes `NetworkPolicy` origin isolation (`infrastructure/openshift/06-pdb-hpa-netpol.yaml`), and single validated configuration loader `PartyModuleProperties.OzoneConnect`.
- **I7 Opportunities & ADR:** Recorded in [ADR-0016](../architecture_decisions/adr-0016-ozone-connect-api-hub-ip-allowlist-v4.md).
- **I8 Gherkin / SDD-BDD Specification:** Recorded in [`features/backlog/opf_141.feature`](../../features/backlog/opf_141.feature) (`9` executable scenarios).
- **Gate A:** Approved on Kaneo card `OPF-141` (`[Gate A] status=APPROVED`).

### Construction
- **C1 Spec-Driven Red-First TDD:**
  - **RED Commit (`9bbbdbd`):** Committed `features/backlog/opf_141.feature`, `Opf141OzoneConnectAllowlistCucumberRunnerTest`, `Opf141OzoneConnectAllowlistStepDefinitions`, `OzoneConnectNetworkPolicyServiceTest`, and `OzoneConnectIpAllowlistWebMvcTest` prior to production implementation.
  - **GREEN Commit:** Implemented pure Java 25 domain/service slice, `OzoneConnectIpAllowlistFilter`, `OzoneConnectSecurityValidationController`, `PartyModuleProperties.OzoneConnect`, Kong/Istio policies, OpenAPI 3.1 contract, STRIDE update, and ADR-0016. Zero inherited tests deleted, skipped, or weakened.
- **C2 Quality, Coverage & I/O Budget Gates:**
  - JaCoCo bundle coverage `>= 85%` (module gate `>= 86%`, security package gate `>= 90%` LINE & INSTRUCTION).
  - Hot-path filter evaluation uses O(1) `Set` lookup (`< 1 ms`, `0` filesystem/network calls); audit queries bounded by `opf.ozone-connect.max-audit-items` (`<= 500`).
  - RBAC enforced on `/internal/sca/ozone-connect/**` (`INTERNAL_OPERATOR`, `LFI`, `AGENT_FTE` only; `401` unauthenticated, `403` `TPP`/`CUSTOMER`).

### Operations
- **O1 Staged Rollout & Automatic Rollback:** Controlled via Twelve-Factor environment flag `OPF_OZONE_CONNECT_ALLOWLIST_ENABLED` (`opf.ozone-connect.enabled`), `OPF_OZONE_CONNECT_ENVIRONMENT` (`PRE_PRODUCTION` / `PRODUCTION`), `OPF_OZONE_CONNECT_ALLOWED_EGRESS_IPS`, `OPF_OZONE_CONNECT_REQUIRE_EDGE_ISOLATION`, and `OPF_OZONE_CONNECT_REQUIRE_API_HUB_PINNING` for `1% -> 10% -> 100%` canary rollout and instant env-only rollback on SLO breach.
- **O2 Monitoring & Nightly Bounded Verification:** `GET /internal/sca/ozone-connect/audit-trail` exposes `chainVerified` and `X-Audit-Chain-Hash` head digest; `POST /internal/sca/ozone-connect/security-validation` runs bounded deterministic checks (`< 250 ms` p95 budget).
- **O3 Change Governance & Gate B:** CAB/ARB evidence pack (`scripts/generate_cab_arb_pack.py`) updated with ADR-0016; PR submitted to `master` awaiting human Gate B review (no self-merge or self-approval).

---

## 2. Security Validation (Penetration Test) Suite Matrix

| Test ID | Nebras Security Validation Scenario | Simulated Source | mTLS / Cert | Path | Expected Outcome |
|---|---|---|---|---|---|
| `SEC-VAL-01` | Non-allowlisted external address with valid Trust Framework cert | Non-allowlisted external IP | Valid Trust Framework cert | `/open-banking/v3.1/aisp/accounts` | `403` `SOURCE_IP_NOT_ALLOWLISTED` |
| `SEC-VAL-02` | Temporarily allowlisted tester IP without mTLS client cert | Temporary tester IP | Missing client cert | `/open-banking/v3.1/aisp/accounts` | `403` `MTLS_CLIENT_CERTIFICATE_REQUIRED` |
| `SEC-VAL-03` | Connectivity-check probe from tester IP without mTLS | Temporary tester IP | Missing client cert | `/ozone-connect/v1/connectivity-check/probe` | `403` `CONNECTIVITY_CHECK_MTLS_REQUIRED` |
| `SEC-VAL-04` | Unknown path under Ozone Connect Base URL from tester IP | Temporary tester IP | Valid cert | `/ozone-connect/v1/unmapped-admin-probe` | `404` `UNKNOWN_OZONE_CONNECT_PATH_REJECTED` |

---

## 3. Twelve-Factor Compliance Table

| Factor | Status | Evidence |
|---|---|---|
| I. Codebase | PASS | Single `COPUR/OPF_Agentive_Platform_V4` repository; environment selection via `OPF_OZONE_CONNECT_ENVIRONMENT` config, zero env-specific code forks |
| II. Dependencies | PASS | No new Maven/npm dependencies added (`0` dependency changes; Java 25 LTS & Spring Boot `4.2.1` locked) |
| III. Config | PASS | All Ozone Connect allowlist flags and egress IPs externalized via `OPF_OZONE_CONNECT_*` env vars in `application.yml` and validated by `PartyModuleProperties` |
| IV. Backing services | PASS | MongoDB and OTLP endpoints remain attached resources externalized via `${MONGODB_URI}` and `${OTEL_EXPORTER_OTLP_ENDPOINT}` |
| V. Build, release, run | PASS | Immutable Maven build artifact combined with per-environment `OPF_OZONE_CONNECT_*` release variables |
| VI. Processes | PASS | Stateless Spring Security filter chain (`SessionCreationPolicy.STATELESS`) |
| VII. Port binding | PASS | Service binds `${SERVER_PORT:8081}` with `server.request.header.forwarded.strategy: framework` |
| VIII. Concurrency | PASS | Java 25 virtual threads (`spring.threads.virtual.enabled: true`) and HPA (`minReplicas: 2`) |
| IX. Disposability | PASS | `server.shutdown: graceful` with `${SHUTDOWN_TIMEOUT:30s}` and idempotent `Idempotency-Key` Security Validation runs |
| X. Dev/prod parity | PASS | Identical `OzoneConnectNetworkPolicyService` and `PartyModuleProperties` validation across `SANDBOX`, `PRE_PRODUCTION`, and `PRODUCTION` |
| XI. Logs | PASS | Unbuffered structured console stdout logging with W3C `traceId`/`spanId`; zero local log files |
| XII. Admin processes | PASS | Security Validation runs as an idempotent authenticated admin API operation (`POST /internal/sca/ozone-connect/security-validation`) |
