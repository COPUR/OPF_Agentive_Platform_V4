# OPF-72 Ozone Connect v2.1 Health Check & Connectivity Endpoints Evidence

- **Card**: `OPF-72` (`[UAE-OF] Ozone Connect health check and connectivity endpoints`)
- **Use Case / Feature**: `UC-OPF-BACKLOG` / `OPF-FS-BACKLOG` / `OPF-F-72`
- **Gherkin Specification**: [opf_72.feature](../../features/backlog/opf_72.feature) (`@OPF-72 @UC-OPF-BACKLOG @OPF-FS-BACKLOG @OPF-F-72 @kaneo-backlog @mvp3`)
- **Owner**: Identity, Security & Platform Connectivity Lead
- **Debt Addressed**: `DEBT-OPF-5F0F89BC` (`gate_b:ci_failed`), `DEBT-OPF-11DDF676` (`gate_b:independent_audit_missing`), `DEBT-OPF-138A90D5` (`gate_b:coverage_below_85`)

## 1. Ozone Connect v2.1 Endpoints & Security Controls

Implemented inside `identity-access/party-data-service` ([OzoneConnectConnectivityController.java](../../identity-access/party-data-service/src/main/java/com/xbank/opf/party/infrastructure/adapter/in/web/OzoneConnectConnectivityController.java), [OzoneConnectConnectivityService.java](../../identity-access/party-data-service/src/main/java/com/xbank/opf/party/application/service/OzoneConnectConnectivityService.java)):

| Endpoint | Security Gate (`ApiSecurityConfig`) | mTLS Client Certificate Enforcement | Response & Secret Hygiene |
|---|---|---|---|
| `GET /hello` | `aud=opf-internal-api`, internal/LFI identity types, `SCOPE_internal:connectivity.check`, client binding (`401`/`403` fail-closed) | Authenticated connectivity probe | Returns `200 OK` (`status=UP`, `ozoneConnectVersion=v2.1`, `mtlsVerified=false`, `responseTimePolicyMs`, `timestamp`). |
| `GET /hello-mtls` | Same RBAC gate + **mandatory** `MtlsCertificateBindingValidator.validateRequest(request, jwt)` | Refuses missing cert (`403 MTLS_CERT_MISSING`), mismatched `cnf.x5t#S256` (`403 MTLS_THUMBPRINT_MISMATCH`), untrusted SPIFFE XFCC (`403 MTLS_SPIFFE_UNTRUSTED`), malformed/expired X.509 (`403`) | Returns `200 OK` (`status=UP`, `mtlsVerified=true`, `responseTimePolicyMs`, `timestamp`). |
| `GET /echo-cert` | Same RBAC gate + **mandatory** `MtlsCertificateBindingValidator.validateRequest(request, jwt)` | Same fail-closed mTLS refusal across Kong `X-Client-Cert-Thumbprint`, Istio `X-Forwarded-Client-Cert`, `X-SSL-Client-Cert`, and Servlet `X509Certificate` | Returns `200 OK` with sanitized public certificate metadata (`thumbprintX5tS256`, `certificateSource`, `peerPrincipal`, `subjectDn`, `issuerDn`, `serialNumber`, `notBefore`, `notAfter`); blocks `PRIVATE KEY`, `Bearer `, `password=`, `client_secret` fail-closed (`400 CERT_SECRET_EXPOSURE_BLOCKED`). |

## 2. Config Loader, I/O Budgets & OpenAPI 3.1 Contract Parity

- **Single Validated Config Loader** ([PartyModuleProperties.java](../../identity-access/party-data-service/src/main/java/com/xbank/opf/party/infrastructure/config/PartyModuleProperties.java), [application.yml](../../identity-access/party-data-service/src/main/resources/application.yml)):
  - `opf.connectivity.enabled: ${OPF_CONNECTIVITY_ENABLED:true}` (kill switch -> `503 CONNECTIVITY_FEATURE_DISABLED`)
  - `opf.connectivity.response-time-policy-ms: ${OPF_CONNECTIVITY_RESPONSE_TIME_POLICY_MS:250}`
- **Layer 1 I/O & Latency Budget** (`OzoneConnectConnectivityIoBudgetTest`): `50` consecutive invocations of all three operations complete well within `250 ms` with `0` database queries, `0` network calls, and `0` filesystem scans on hot paths.
- **OpenAPI 3.1 Contract Parity**: Added `/hello`, `/hello-mtls`, `/echo-cert` and schemas to [opf-agentive-platform-v4-api-contract-v0.1.0-openapi-3.1.yaml](../api/opf-agentive-platform-v4-api-contract-v0.1.0-openapi-3.1.yaml) (`paths=48, operations=55, refs=124`, verified against Spring `RequestMappingHandlerMapping`).

## 3. RED-First TDD, Regression & JaCoCo Coverage Evidence

- **RED Commit**: `1cecdc3` verified failing before GREEN implementation.
- **Surefire Results**: `248` tests run, `0` failures, `0` errors, `0` skipped; cumulative `MVP-3.manifest` PASS (`verify` + `-Dgroups="mvp|mvp2|mvp3"`).
- **JaCoCo Coverage (`identity-access/party-data-service`, gate >= 86%)**:
  - Bundle: **`LINE = 91.77%` (`4463/4863`)**, **`INSTRUCTION = 91.18%` (`22513/24692`)**
  - `OzoneConnectConnectivityService`: **`100.00%` LINE (`49/49`), `98.95%` INSTRUCTION (`189/191`)**
  - `OzoneConnectConnectivityController`: **`93.33%` LINE (`42/45`), `92.64%` INSTRUCTION (`239/258`)**
  - `OzoneConnectConnectivityException`, `OzoneConnectEchoCertResponse`, `OzoneConnectHelloResponse`, `PresentedCertificateMetadata`: **`100.00%` LINE & INSTRUCTION**
- **Policy & Secret Scans**: All 13 repo policy validators PASS, hexagonal domain purity `0` violations, `gitleaks` `0` leaks.

## 4. Twelve-Factor App Compliance Table

| Factor | Status | Evidence |
|---|---|---|
| I. Codebase | PASS | Single repository (`COPUR/OPF_Agentive_Platform_V4`); identical artifact across environments. |
| II. Dependencies | PASS | Java 25 LTS (`--release 25`), Spring Boot 4.2.1; zero new dependencies added (`validate_java_lts_boot4.py` PASS). |
| III. Config | PASS | `OPF_CONNECTIVITY_ENABLED` and `OPF_CONNECTIVITY_RESPONSE_TIME_POLICY_MS` loaded solely through `PartyModuleProperties` (`validate_service_capacity_12factor.py` PASS). |
| IV. Backing services | PASS | Connectivity probes are pure zero-dependency health/mTLS boundary checks with no hidden external coupling. |
| V. Build, release, run | PASS | Standard immutable Maven JAR build; runtime policy and kill switch strictly via env vars. |
| VI. Processes | PASS | 100% stateless, read-only, zero local-disk I/O (`OzoneConnectConnectivityIoBudgetTest` verified). |
| VII. Port binding | PASS | Bound via Spring Boot `${SERVER_PORT:8081}` with forwarded header strategy `framework`. |
| VIII. Concurrency | PASS | Lock-free stateless handlers scaling linearly across pods/virtual threads. |
| IX. Disposability | PASS | Graceful shutdown (`30s` phase timeout); repeated calls are strictly idempotent with zero side effects. |
| X. Dev/prod parity | PASS | Reuses production `MtlsCertificateBindingValidator` (RFC 8705 `cnf.x5t#S256`, Kong thumbprint, Istio XFCC, Servlet X.509) and Spring Security filter chain. |
| XI. Logs | PASS | Structured stdout console logging only; zero secrets/tokens echoed or logged (`gitleaks` clean). |
| XII. Admin processes | PASS | Zero admin mutation endpoints; read-only diagnostic connectivity probes only. |
