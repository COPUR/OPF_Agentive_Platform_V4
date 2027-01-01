# ADR-0018: TPP Sandbox Local O3 Functions Replacing Hosted O3 Utilities

- **Status:** Accepted
- **Date:** 2027-01-01
- **Owner and Approvers:** OPF Chief, Business Architect, Technology Architect, Security Architect (Human Accountable at Gate A & Gate B)
- **Card / Traceability:** `OPF-142` (`UC-OPF-BACKLOG` / `OPF-FS-BACKLOG` / `OPF-F-142`)
- **Published Sources:**
  - Nebras Open Finance — *O3 Utilities in Postman* (`https://nebras-open-finance.com/tech/tpp-standards/security/fapi/o3-utils`)
  - Nebras Postman collection (`https://github.com/Nebras-Open-Finance/postman`, commit *"replace o3 utils with local functions"*, published 28 Dec 2026)
  - Nebras Community Standards (`https://github.com/Nebras-Open-Finance/community-standards/commit/8e9578e588b8188`)

## Context

Prior to 28 December 2026, UAE Open Finance (Al Tareq / Nebras) TPP sandbox workflows relied on hosted O3 Utility endpoints (`/o3/v1.0/message-signature` and `/o3/v1.0/message-encryption`) to build signed JWTs and encrypted PII blobs during sandbox testing. Sending private signing keys or cleartext PII over HTTP to an external utility service introduces unnecessary key-exposure risk, network latency, and fragile CI coupling.

On 28 December 2026, Nebras updated the official Postman collection (`replace o3 utils with local functions`), TPP getting-started guides (`v2.1`, `v2.2-rc2`), and the FAPI *O3 Utilities in Postman* reference so all three cryptographic preparation steps execute locally via pre-request functions with published JWT/PII body templates:
1. **Prepare Encrypted PII:** Nested JWS (`PS256`) wrapped inside compact JWE (`RSA-OAEP-256` + `A256GCM`) carrying UAE `IBAN` creditor details, `UserName`, `TradingName`, `aud = issuer`, `iat`, `nbf`, `exp`, and `jti`.
2. **Prepare request object JWT for PAR end-point:** Signed `PS256` JAR (`typ: oauth-authz-req+jwt`) carrying `aud = issuer`, `iss = client_id`, `iat`/`nbf`/`exp` bounds, RFC 7636 PKCE `S256` `code_challenge`, and `authorization_details` embedding `PersonalIdentifiableInformation`.
3. **Prepare Client Assertion (`private_key_jwt`):** Signed `PS256` RFC 7523 client assertion (`iss = sub = client_id`, `aud = issuer`, `iat`/`nbf`/`exp`, unique `jti`, `kid`).

## Options Considered

1. **Continue Calling Hosted O3 Utility Endpoints in Sandbox Tests (Rejected):** Fails against the updated 28 Dec 2026 Nebras Postman collection and leaks private key material outside the TPP trust boundary.
2. **Mock String Tokens Without Real Cryptography (Rejected):** Cannot catch `PS256` parameter errors, `RSA-OAEP-256` / `A256GCM` AAD failures, ISO 13616 UAE IBAN errors, or `aud != issuer` / expiry mismatches in OPF's TPP conformance harness.
3. **Pure Java 25 JCA Local O3 Hexagonal Slice + SDK Toolkit + Secret-Free Postman Collection (Chosen):**
   - Implement hexagonal use case `ManageTppSandboxLocalO3UseCase` and pure Java 25 service `TppSandboxLocalO3Service` in `identity-access/party-data-service` backed by `JcaTppLocalO3CryptoAdapter` (real `RSASSA-PSS` `PS256`, `RSA-OAEP-256` + `A256GCM` nested JWE, and RFC 7636 PKCE `S256`) with zero external dependencies and zero outbound network calls.
   - Enforce fail-closed rejection (`400 HOSTED_O3_UTILITIES_DEPRECATED_LOCAL_ONLY` at runtime; `BindValidationException` at startup) if any caller or config attempts to route signing or encryption through deprecated hosted O3 utility endpoints.
   - Provide `NebrasLocalO3Toolkit` in `opf-nebras-java-sdk`, integrate local O3 preparation into `AlTareqConformanceHarness`, and publish a secret-free local Postman collection at `infrastructure/sandbox/postman/nebras-tpp-local-o3-functions.postman_collection.json`.

## Decision

Adopt **Option 3**:
1. Expose RBAC-protected sandbox endpoints under `/portal/sandbox/tpp/o3-local/{templates,prepare,verify,preparations,audit-trail}` governed by `ApiSecurityConfig` (`opf-developer-api`, `SCOPE_portal:tpp.apply`, `TPP` / `INTERNAL_OPERATOR`, RFC 8705 mTLS thumbprint binding).
2. Validate every request fail-closed: enforce ISO 13616 Mod-97 UAE IBAN checksums, non-blank `UserName`/`TradingName`, HTTPS `issuer` (`aud = issuer`), bounded JWT TTL (`30..300` seconds), `Idempotency-Key` SHA-256 payload fingerprinting (`201` first write, `200` idempotent replay, `409` conflict), and an append-only SHA-256 hash-chained audit trail with zero raw keys or PII.
3. Enforce single validated configuration loading via `PartyModuleProperties.TppSandboxO3Local` (`opf.tpp-sandbox.o3-local.*`), failing fast on startup if `reject-hosted-o3-utils=false` or `default-issuer` is non-HTTPS.

## Consequences

- **Positive:** Keeps private keys strictly local; aligns OPF TPP sandbox, Al Tareq conformance harness, and `opf-nebras-java-sdk` with Nebras `v2.1` and `v2.2-rc2` local Postman functions; adds zero new Maven dependencies.
- **Trade-offs:** Callers using legacy hosted `/o3/v1.0/*` URLs are rejected fail-closed and must migrate to local pre-request functions or `/portal/sandbox/tpp/o3-local/prepare`.

## Security, Compliance, Resilience, and Data Impacts

- **Security & Key Isolation:** Ephemeral RSA-2048 keys generated in-memory for sandbox verification; zero PEM private keys committed in git (`gitleaks` clean); real `PS256` and `RSA-OAEP-256` + `A256GCM` authenticated encryption.
- **Compliance & Audit:** SHA-256 hash-chained audit records verify `hostedO3CallsCount == 0` on every operation without logging raw PII (`UserName`, `TradingName`, `creditorIban` are never written to audit records).
- **Resilience & Enforced I/O Budgets:** Bounded O(1) idempotency map (`opf.tpp-sandbox.o3-local.max-items <= 500`), zero N+1 scans, `< 250 ms` query latency budget, and zero filesystem scans (`Files.walk`, `Files.list`, `java.io.File` verified absent).

## Test and CI Evidence

- Gherkin feature (zero boilerplate meta-steps): [`features/backlog/opf_142.feature`](../../features/backlog/opf_142.feature)
- Executable BDD runner & steps: `Opf142TppSandboxLocalO3CucumberRunnerTest`, `Opf142TppSandboxLocalO3StepDefinitions`
- Unit, crypto tamper, concurrency, config fail-fast & I/O budget tests: `TppSandboxLocalO3ServiceTest`
- WebMvc HTTP RBAC, idempotency, OpenAPI parity tests: `TppSandboxLocalO3WebMvcTest`
- SDK local crypto toolkit tests: `NebrasLocalO3ToolkitTest`
- Conformance suite integration: `AlTareqConformanceHarness`, `OfJ1ToJ5AlTareqConformanceSuiteTest`

## Documentation and Traceability Links

- [HLD](../hld_document_v4.md) | [LLD](../lld_document_v4.md) | [mTLS & FAPI 2.0 Controls](../mtls_caap_fapi2_controls_v4.md)
- [Nebras SDK Migration Guide](../nebras_sdk_migration_guide_v4.md)
- [STRIDE Threat Model](../security/stride-threat-model-v4.md)
- [OpenAPI 3.1 Contract](../api/opf-agentive-platform-v4-api-contract-v0.1.0-openapi-3.1.yaml)
- [Local Postman Collection](../../infrastructure/sandbox/postman/nebras-tpp-local-o3-functions.postman_collection.json)
- [OPF-142 AIDLC & CI Evidence](../ci/opf-142-tpp-sandbox-local-o3-functions-v4.md)
