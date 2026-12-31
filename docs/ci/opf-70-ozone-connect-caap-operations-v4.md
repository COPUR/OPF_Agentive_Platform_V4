# OPF-70 Ozone Connect CAAP v2.1 Operations Evidence

- **Card**: `OPF-70` (`[UAE-OF] Centralised Authentication and Authorisation Platform (CAAP) operations on Ozone Connect`)
- **Use Case / Feature**: `UC-OPF-BACKLOG` / `OPF-FS-BACKLOG` / `OPF-F-70`
- **Gherkin Specification**: [opf_70.feature](../../features/backlog/opf_70.feature) (`@OPF-70 @UC-OPF-BACKLOG @OPF-FS-BACKLOG @OPF-F-70 @kaneo-backlog @mvp3`)
- **Owner**: Identity, Security & Open Finance Architecture Lead

## 1. BIAN Service Domain & Control Record Mapping

Implemented within the **Party Authentication & Customer Access Entitlement** bounded context inside `identity-access/party-data-service` (pure Java 25 domain records and single-domain atomic state transitions; zero cross-domain DB/HTTP calls):

| CAAP v2.1 Operation | HTTP Endpoint (`/internal/ozone-connect/caap/v2.1/...`) | BIAN Action Term | Control Record & State Transition | Idempotency |
|---|---|---|---|---|
| Register Initialise | `POST /registrations/initialise` | Initiate | `CaapRegistration` (`-> INITIATED`) | `Idempotency-Key` (`REG_INIT`) |
| Register Complete | `POST /registrations/{registrationId}/complete` | Execute | `CaapRegistration` (`INITIATED -> ACTIVE`) | `Idempotency-Key` (`REG_COMPLETE`) |
| Deregister | `POST /registrations/{registrationId}/deregister` | Control | `CaapRegistration` (`INITIATED\|ACTIVE -> DEREGISTERED`) | `Idempotency-Key` (`REG_DEREGISTER`) |
| Consent Augment | `POST /consents/{consentId}/augment` | Update | `CaapAugmentedConsent` (`-> AUGMENTED`, requires `AwaitingAuthorisation` + `ACTIVE` registration) | `Idempotency-Key` (`CONSENT_AUGMENT`) |
| Consent Validate | `POST /consents/{consentId}/validate` | Retrieve | Read-only check of `Authorised` `Consent`, `ACTIVE` registration, `AUGMENTED` consent, `VERIFIED` challenge | Read-only inquiry |
| User Challenge Initialise | `POST /challenges/initialise` | Initiate | `CaapChallenge` (`-> INITIATED`, bounded `challengeTtlSeconds`) | `Idempotency-Key` (`CHALLENGE_INIT`) |
| User Challenge Query | `GET /challenges/{challengeId}` | Retrieve | `CaapChallenge` (`INITIATED -> EXPIRED` when `now >= expiresAt`) | Read-only inquiry |
| User Challenge Complete | `POST /challenges/{challengeId}/complete` | Execute | `CaapChallenge` (`INITIATED -> VERIFIED` + atomic `Consent.authorize`; `FAILED`/`EXPIRED` fails closed with zero unauthorised consent mutation) | `Idempotency-Key` (`CHALLENGE_COMPLETE`) |
| PII Decrypt | `POST /pii/decrypt` | Execute | Decrypts AES-256-GCM compact JWE via `CaapPiiCipherPort` (`Fapi2JarmAndJweService`); tampered JWE fails closed | Stateless crypto |
| Account/Policy Listing | `GET /customers/{customerId}/holdings` | Retrieve | Bounded customer `ACCOUNT` and `POLICY` listing (`limit <= OPF_CAAP_MAX_ITEMS`) | Read-only inquiry |

## 2. Security, Scale & OpenAPI 3.1 Parity

- **Resource-Server Security Gate** ([ApiSecurityConfig.java](../../identity-access/party-data-service/src/main/java/com/xbank/opf/party/infrastructure/config/security/ApiSecurityConfig.java)): `/internal/ozone-connect/caap/**` requires `aud=opf-internal-api`, `SCOPE_internal:caap.operations`, client/mTLS confirmation binding, and internal/LFI identity types (`LFI`, `INTERNAL_OPERATOR`, `AGENT_FTE`); `TPP` (`403`) and unauthenticated (`401`) callers fail closed.
- **Scale & Layer 1/3 Controls** ([PartyModuleProperties.java](../../identity-access/party-data-service/src/main/java/com/xbank/opf/party/infrastructure/config/PartyModuleProperties.java), [application.yml](../../identity-access/party-data-service/src/main/resources/application.yml)):
  - Kill switch `opf.caap.enabled: ${OPF_CAAP_ENABLED:true}` (`503 CAAP_FEATURE_DISABLED` when `false`).
  - Bounded store & page cap `opf.caap.max-items: ${OPF_CAAP_MAX_ITEMS:50}` (`422 CAAP_LIMIT_EXCEEDED` / bounded holdings page).
  - Challenge expiry `opf.caap.challenge-ttl-seconds: ${OPF_CAAP_CHALLENGE_TTL_SECONDS:300}`.
  - Verified by `CaapOperationsIoBudgetTest` (`<= 250 ms` latency budget, zero filesystem scans on request paths).
- **OpenAPI 3.1 Contract Parity**: All 10 paths and schemas added to [opf-agentive-platform-v4-api-contract-v0.1.0-openapi-3.1.yaml](../api/opf-agentive-platform-v4-api-contract-v0.1.0-openapi-3.1.yaml) (`paths=55, operations=62, refs=139`, verified against live Spring `RequestMappingHandlerMapping` in `OzoneConnectCaapControllerWebMvcTest`).

## 3. TDD, Regression & JaCoCo Coverage Evidence

- **RED-First Commit**: `7f1eaf7` (`OPF-70 (RED): add Gherkin feature and failing Ozone Connect CAAP v2.1 BDD, unit, WebMvc, and I/O budget tests`) committed and verified failing before GREEN implementation.
- **Surefire Results**: `249` tests run, `0` failures, `0` errors, `0` skipped; cumulative `MVP-3.manifest` PASS (both full `verify` and `-Dgroups="mvp|mvp2|mvp3"`).
- **JaCoCo Coverage (`identity-access/party-data-service`, gate >= 86%)**:
  - Bundle: **`LINE = 92.01%` (`4667/5072`)**, **`INSTRUCTION = 91.45%` (`23764/25986`)**
  - `OzoneConnectCaapService`: `LINE = 98.93%` (`185/187`), `INSTRUCTION = 96.65%` (`982/1016`)
  - `OzoneConnectCaapController`: `LINE = 94.74%` (`36/38`), `INSTRUCTION = 98.40%` (`184/187`)
  - `InMemoryCaapRepositoryAdapter`: `LINE = 100.00%` (`32/32`), `INSTRUCTION = 99.42%` (`172/173`)
  - `AesGcmCaapPiiCipherAdapter`, `CaapChallenge`, `CaapCustomerHolding`, `CaapConsentValidationResult`, `CaapDecryptedPiiResult`, `CaapOperationStatus`, `CaapException`: `100.00%` LINE & INSTRUCTION
  - `CaapAugmentedConsent`: `LINE = 100.00%` (`4/4`), `INSTRUCTION = 89.47%`
  - `CaapRegistration`: `LINE = 85.71%` (`6/7`), `INSTRUCTION = 97.70%`

## 4. Twelve-Factor Compliance Summary

| Factor | Status | Evidence |
|---|---|---|
| I–II. Codebase & Dependencies | PASS | Single repo, Java 25 LTS (`--release 25`), Spring Boot 4.2.1 (`validate_java_lts_boot4.py` PASS). |
| III–IV. Config & Backing Services | PASS | `OPF_CAAP_ENABLED`, `OPF_CAAP_MAX_ITEMS`, `OPF_CAAP_CHALLENGE_TTL_SECONDS` loaded solely via `PartyModuleProperties` (`validate_service_capacity_12factor.py` PASS). |
| V–IX. Build/Run, Stateless Processes, Port Binding, Concurrency, Disposability | PASS | Stateless resource-server endpoints, process-ephemeral AES-256-GCM JWE key (zero hardcoded secrets, `gitleaks` 0 leaks), graceful shutdown configured. |
| X–XII. Parity, Logs, Admin | PASS | Structured stdout logging only (zero `System.out` / raw PII logs), hexagonal domain purity (`0` framework imports in `domain/**`). |
