# OPF-142: [UAE-OF] TPP Sandbox Tooling — Local O3 Functions Replacing Hosted O3 Utilities

- **Card:** `OPF-142` (`UC-OPF-BACKLOG` / `OPF-FS-BACKLOG` / `OPF-F-142`, TaskId `jic7i39vp4nj1s45mrq2pdgf`, Band `S3`, RoutingTier `T1`)
- **Published Sources:**
  - O3 Utilities in Postman: `https://nebras-open-finance.com/tech/tpp-standards/security/fapi/o3-utils`
  - Nebras Postman collection (`https://github.com/Nebras-Open-Finance/postman`, commit *"replace o3 utils with local functions"*, published 28 Dec 2026)
  - Nebras Community Standards (`https://github.com/Nebras-Open-Finance/community-standards/commit/8e9578e588b8188`)
- **Gherkin Specification:** [`features/backlog/opf_142.feature`](../../features/backlog/opf_142.feature) (`9` pure domain scenarios; zero boilerplate repo/PR meta-steps)
- **ADR:** [`docs/architecture_decisions/adr-0018-tpp-sandbox-local-o3-postman-functions-v4.md`](../architecture_decisions/adr-0018-tpp-sandbox-local-o3-postman-functions-v4.md)
- **Local Postman Collection:** [`infrastructure/sandbox/postman/nebras-tpp-local-o3-functions.postman_collection.json`](../../infrastructure/sandbox/postman/nebras-tpp-local-o3-functions.postman_collection.json)
- **Functional Size (COSMIC / ISO 19761):** `8 CFP` (`2 E + 3 R + 1 W + 2 X`; `FP1` Card intake and specification `3 CFP`, `FP2` Change implementation and verification `5 CFP`; `3 SP`)

---

## 1. Full Untruncated Specification & Acceptance Criteria

1. **Local Execution of All Three Nebras O3 Steps (Zero Hosted O3 Utility Calls):**
   - **Step 1 — Prepare Encrypted PII (`PREPARE_ENCRYPTED_PII`):** Build UAE Open Finance PII payload containing ISO 13616 Mod-97 verified UAE creditor IBAN (`AE` + 21 digits), `UserName`, `TradingName`, `CreditorName`, `PaymentContextCode`, `iss = clientId`, `aud = issuer`, bounded `iat`/`nbf`/`exp`, and `jti`; sign inner JWS using `PS256` (`RSASSA-PSS` + SHA-256 + MGF1-SHA256) and wrap in compact 5-part JWE (`RSA-OAEP-256` + `A256GCM`, `cty = JWT`) using the LFI/API Hub public encryption key.
   - **Step 2 — Prepare request object JWT for PAR end-point (`PREPARE_PAR_REQUEST_OBJECT`):** Sign RFC 9101 / RFC 9126 / FAPI 2.0 PAR Request Object JWT (`alg = PS256`, `typ = oauth-authz-req+jwt`) binding `aud = issuer`, `iss = client_id = clientId`, bounded `iat`/`nbf`/`exp`, unique `jti`, RFC 7636 PKCE `S256` `code_challenge`, and `authorization_details` embedding `PersonalIdentifiableInformation` encrypted PII.
   - **Step 3 — Prepare Client Assertion (`PREPARE_CLIENT_ASSERTION`):** Sign RFC 7523 `private_key_jwt` Client Assertion (`alg = PS256`, `typ = JWT`) binding `iss = sub = clientId`, `aud = issuer`, bounded `iat`/`nbf`/`exp`, `kid`, and unique `jti`.
2. **Fail-Closed Rejection of Deprecated Hosted O3 Utilities & Invalid Inputs:**
   - Any attempt to route signing/encryption via hosted O3 utility paths (`/o3/v1.0/message-signature`, `/o3/v1.0/message-encryption`, `useHostedO3Utils=true`) is rejected fail-closed with HTTP `400` (`HOSTED_O3_UTILITIES_DEPRECATED_LOCAL_ONLY`) and zero partial state persisted.
   - Invalid UAE IBAN checksum, missing `UserName`/`TradingName`, out-of-bounds JWT TTL (`< 30s` or `> 300s`), non-HTTPS `issuer`/`redirectUri`, or unsupported Nebras spec release (`v2.1`, `v2.2-rc2`, `v2.2`) fails closed with explicit error codes and zero partial state.
3. **Idempotency & Append-Only SHA-256 Hash-Chained Audit Trail:**
   - Identical `Idempotency-Key` + identical SHA-256 payload fingerprint returns HTTP `200` with `X-Idempotent-Replay: true` and zero duplicate records or audit entries; payload mismatch on same key returns HTTP `409` (`IDEMPOTENCY_KEY_PAYLOAD_CONFLICT`).
   - Audit records record `hostedO3CallsCount = 0` and maintain a tamper-evident SHA-256 hash chain without persisting raw private keys or raw PII.
4. **Enforced I/O Budget Gates (No Filesystem Scans, No N+1 Queries, Bounded Store & Latency):**
   - Preparation store caps capacity at `opf.tpp-sandbox.o3-local.max-items` (`<= 500`), performs O(1) `ConcurrentHashMap` idempotency lookup (zero N+1 queries), serves bounded queries within `< 250 ms` p95 latency budget, and contains zero filesystem scans (`Files.walk`, `Files.list`, `java.io.File` verified absent in production service/controller).
5. **Single Validated Configuration Loader & Twelve-Factor Externalization:**
   - `PartyModuleProperties.TppSandboxO3Local` (`opf.tpp-sandbox.o3-local.*`) refuses startup (`BindValidationException`) if `reject-hosted-o3-utils=false` while enabled, or if `default-issuer` is non-HTTPS or references a hosted O3 utility path.

---

## 2. Gate A Debt Clearance Matrix

| Debt ID | Severity | Finding Summary | Resolution & Verification Evidence |
|---|---|---|---|
| `DEBT-OPF-27E0A257` | major | Boilerplate non-domain Gherkin describing repo changes and opening a PR instead of executable domain behaviour | Replaced all boilerplate repo/PR meta-scenarios in `features/backlog/opf_141.feature` and `features/backlog/opf_77.feature` (and matching step definitions) with pure domain scenarios while preserving 100% of test assertions; authored `features/backlog/opf_142.feature` exclusively in pure UAE Open Finance domain language (`0` repo/PR meta-steps across the entire repo). |
| `DEBT-OPF-BAA98FBB` | major | Truncated specification cut off mid-sentence at `'enforced I/O budget gates (no filesystem scans, no N+'` | Documented complete, untruncated specification and explicit I/O budget criteria (no filesystem scans, no N+1 queries, bounded `max-items <= 500` store, `< 250 ms` query budget) in this evidence document, ADR-0018, `features/backlog/opf_142.feature` (`@io-budget` scenario), and `TppSandboxLocalO3ServiceTest`. |
| `DEBT-OPF-E43C7690` | major | Boilerplate Gherkin omits actual card acceptance criteria using `'Given the repository COPUR/OPF_Agentive_Platform_V4 at main'` | Eliminated every `'Given the repository COPUR/OPF_Agentive_Platform_V4'` step across `features/backlog/` and implemented 9 concrete executable domain scenarios in `features/backlog/opf_142.feature` wired to real Java 25 JCA `PS256` and `RSA-OAEP-256`/`A256GCM` execution via `Opf142TppSandboxLocalO3CucumberRunnerTest`. |

---

## 3. AIDLC & BDAT Phase Traceability

### Inception
- **I1–I2 Intention & Requirements:** Align OPF's TPP sandbox endpoints, Al Tareq conformance harness (`AlTareqConformanceHarness`), standalone TPP SDK (`opf-nebras-java-sdk`), and Postman tooling with the 28 Dec 2026 Nebras local O3 pre-request functions (`v2.1` and `v2.2-rc2`).
- **I3–I6 BDAT Views:**
  - **Business:** Regulated UAE Open Finance TPP sandbox & conformance journey preparation (Encrypted PII, PAR Request Object, `private_key_jwt` Client Assertion) with zero third-party utility key sharing.
  - **Data:** Pure Java 25 immutable domain records (`TppSandboxO3Policy`, `TppLocalO3PrepareCommand`, `TppLocalO3Artifacts`, `TppLocalO3VerificationCommand`, `TppLocalO3VerificationResult`, `TppLocalO3TemplateDescriptor`, `TppLocalO3AuditRecord`).
  - **Application:** Hexagonal inbound port `ManageTppSandboxLocalO3UseCase`, pure service `TppSandboxLocalO3Service`, outbound ports `TppLocalO3CryptoPort`, `TppLocalO3PreparationStorePort`, `TppLocalO3AuditPort`, plus `NebrasLocalO3Toolkit` in `opf-nebras-java-sdk`.
  - **Technology:** Java 25 LTS (`--release 25`), Spring Boot `4.2.1`, Jackson 3 (`tools.jackson.databind`), JCA `RSASSA-PSS` (`PS256`), `RSA/ECB/OAEPPadding` (`RSA-OAEP-256`), `AES/GCM/NoPadding` (`A256GCM`), RFC 7636 PKCE `S256`, stateless OAuth2 + RFC 8705 mTLS resource-server protection (`/portal/sandbox/tpp/o3-local/**`).
- **I7–I8 ADR & Gherkin:** [ADR-0018](../architecture_decisions/adr-0018-tpp-sandbox-local-o3-postman-functions-v4.md) and [`features/backlog/opf_142.feature`](../../features/backlog/opf_142.feature).

### Construction
- **C1 Spec-Driven Red-First TDD:**
  - **RED Commit (`0d29453`):** Committed `features/backlog/opf_142.feature`, boilerplate debt cleanup in `opf_141.feature` & `opf_77.feature`, and failing `Opf142TppSandboxLocalO3CucumberRunnerTest`, `Opf142TppSandboxLocalO3StepDefinitions`, `TppSandboxLocalO3ServiceTest`, `TppSandboxLocalO3WebMvcTest`, and `NebrasLocalO3ToolkitTest`; verified compilation failure before implementing production code.
  - **GREEN Commit:** Implemented full hexagonal domain/application/infrastructure slice in `identity-access/party-data-service`, `NebrasLocalO3Toolkit` in `opf-nebras-java-sdk`, `AlTareqConformanceHarness` integration, secret-free Postman collection, OpenAPI 3.1 contract, STRIDE threat model update, SDK migration guide update, and ADR-0018.
- **C2 Quality, Coverage & Security Gates:**
  - JaCoCo gates `>= 86%` on both `identity-access/party-data-service` (with `>= 90%` LINE & INSTRUCTION on `com.xbank.opf.party.infrastructure.config.security`) and `opf-nebras-java-sdk`.
  - Zero tests deleted, skipped, or weakened; cumulative `regression/MVP-3.manifest` verified green.
  - Zero secrets committed (`gitleaks` verified exit `0`).

---

## 4. Twelve-Factor Compliance Table

| Factor | Status | Evidence |
|---|---|---|
| I. Codebase | PASS | Single `COPUR/OPF_Agentive_Platform_V4` repository; local O3 policy driven solely by `OPF_TPP_SANDBOX_*` config with zero env-specific code forks |
| II. Dependencies | PASS | Zero new Maven or npm dependencies added; uses built-in Java 25 JCA (`RSASSA-PSS`, `RSA-OAEP-256`, `AES/GCM/NoPadding`); Java 25 LTS & Spring Boot `4.2.1` locked |
| III. Config | PASS | All `opf.tpp-sandbox.o3-local.*` properties externalized via `OPF_TPP_SANDBOX_*` env placeholders in `application.yml` and fail-fast validated in `PartyModuleProperties` |
| IV. Backing services | PASS | MongoDB and OTLP remain attached resources via `${MONGODB_URI}` and `${OTEL_EXPORTER_OTLP_ENDPOINT}`; zero external hosted O3 Utility dependency |
| V. Build, release, run | PASS | Immutable Maven artifacts paired with externalized runtime environment configuration |
| VI. Processes | PASS | Stateless Spring Security filter chain (`SessionCreationPolicy.STATELESS`); ephemeral runtime sandbox keys |
| VII. Port binding | PASS | Binds `${SERVER_PORT:8081}` with `server.request.header.forwarded.strategy: framework` |
| VIII. Concurrency | PASS | Java 25 virtual threads (`spring.threads.virtual.enabled: true`) and thread-safe idempotent store/audit adapters verified under 16-way concurrency test |
| IX. Disposability | PASS | Graceful shutdown (`30s`) and deterministic `Idempotency-Key` replay semantics |
| X. Dev/prod parity | PASS | Identical `TppSandboxLocalO3Service`, `JcaTppLocalO3CryptoAdapter`, and startup config validation across all environments |
| XI. Logs | PASS | Unbuffered structured console stdout logging with W3C `traceId`/`spanId`; zero local log files; zero raw PII or private keys logged |
| XII. Admin processes | PASS | Local O3 template discovery, bundle preparation, cryptographic verification, and audit inspection run via authenticated idempotent API endpoints |
