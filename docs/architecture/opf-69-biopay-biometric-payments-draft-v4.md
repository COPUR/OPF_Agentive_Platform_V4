# OPF-69: UAE Open Finance BioPay Biometric Payments (`v2.2-alpha1` Draft) — Design Note & Contract Stub Architecture

- **Card**: `OPF-69` (`[UAE-OF] BioPay biometric payments (upcoming draft): BPIP instrument query and ICP identity token`)
- **Specification Status**: **Upcoming Draft (`v2.2-alpha1`) — Draft only** (non-production contract stub; gated behind `OPF_BIOPAY_DRAFT_ENABLED`)
- **Source**: Nebras Open Finance Community Standards (`v2.2-alpha1`, BPIP `POST /instrument-query`, ICP identity token)
- **Owner**: Open Finance Payments & Identity Architecture Lead

## 1. Consentless Biometric Payment Journey Overview

UAE BioPay introduces a proposed consentless point-of-sale and digital-commerce payment journey where biometric customer authentication is performed exclusively by the government identity authority (**ICP**), eliminating per-transaction TPP consent redirects while preserving strong customer authentication:

1. **Biometric Identification (ICP)**: Customer presents biometrics to an ICP-certified terminal. ICP verifies liveness and identity and issues a short-lived, signed and encrypted **ICP identity token** (`icpIdentityTokenJwe`) bound to a pseudonymous customer hash (`subHash`).
2. **BPIP Authentication (`client_credentials` + mTLS)**: The **Biometric Payment Initiation Provider (BPIP)** (merchant acquirer) obtains an OAuth 2.1 `client_credentials` access token bound to its QWAC/mTLS certificate (`cnf.x5t#S256`) and carrying the mandatory Trust Framework role **`biometric-payments`** (`scope: openfinance:biometric-payments`).
3. **Instrument Query (`POST /instrument-query`)**: The BPIP sends a JWS-signed, AES-256-GCM JWE-encrypted request (`icpIdentityTokenJwe`, `encryptedRequestJwe`, `requestJwsSignature`) through the API Hub to the LFI.
4. **LFI Instrument Resolution & Rail Routing**: The LFI verifies the BPIP `biometric-payments` role, validates the JWS signature, decrypts the JWE payloads in volatile memory, rejects any raw biometric fields fail-closed, resolves the customer's eligible payment instruments across supported rails (**`INSTANT_PAYMENTS`** — Aani/IPP, **`CBDC`** — Digital Dirham / mBridge, and **`NATIONAL_CARD_SCHEME`** — Jaywan), and returns a JWS-signed, AES-256-GCM JWE-encrypted response (`encryptedInstrumentPayloadJwe`, `responseJwsSignature`).
5. **Payment Execution (Downstream Rail)**: Using the returned tokenized instrument handle, the BPIP initiates settlement over the selected rail (`INSTANT_PAYMENTS`, `CBDC`, or `NATIONAL_CARD_SCHEME`).

## 2. Cryptographic & Zero-Biometric Privacy Invariants

| Control | Requirement | Enforcement Mechanism |
|---|---|---|
| **Request Confidentiality & Integrity** | `POST /instrument-query` payloads (`icpIdentityTokenJwe` + `encryptedRequestJwe`) MUST be encrypted with AES-256-GCM JWE and signed with detached JWS (`RS256`/`PS256`/`ES256`) | `BioPayCryptoPort` (`AesGcmJwsBioPayCryptoAdapter`) verifies JWS signature before JWE decryption; unsigned or tampered envelopes fail closed (`400 BIOPAY_INVALID_SIGNATURE` / `BIOPAY_INVALID_ENCRYPTION`). |
| **Response Confidentiality & Integrity** | Returned payment instrument handles and rail metadata MUST be JWE-encrypted and JWS-signed | `BioPayInstrumentQueryStubService` encrypts instrument JSON into `encryptedInstrumentPayloadJwe` and computes detached `responseJwsSignature`. |
| **Zero Biometric Storage & Logging** | **No biometric data is stored or logged** anywhere in OPF (zero facial embeddings, fingerprint minutiae, iris scans, raw biometric templates, or raw ICP biometric blobs) | Static schema guard (`BioPayDraftSpecVerifier`) bans biometric fields from OpenAPI stubs; runtime guard (`BioPayInstrumentQueryStubService`) rejects any payload containing forbidden biometric keys (`400 BIOPAY_BIOMETRIC_DATA_FORBIDDEN`); persistence stores only non-biometric `queryId`/idempotency metadata; structured logs emit zero payload contents. |
| **BPIP Role & Scope Isolation** | Only BPIPs with the Trust Framework **`biometric-payments`** role (`openfinance:biometric-payments`) may invoke `POST /instrument-query` | Dual enforcement: `ApiSecurityConfig` requires `aud=opf-open-finance-api`, `TPP`, `SCOPE_openfinance:biometric-payments`, and mTLS/client binding; `BioPayInstrumentQueryStubService` enforces `biometric-payments` role (`403 BIOPAY_ROLE_FORBIDDEN`), writing zero state on failure. |

## 3. Contract Stubs & BIAN Domain Mapping

- **Standalone Draft OpenAPI 3.1 Contract Stub**: [biopay-v2.2-alpha1-instrument-query-stub-openapi-3.1.yaml](../api/biopay-v2.2-alpha1-instrument-query-stub-openapi-3.1.yaml) (`x-spec-status: upcoming-draft`, `x-biometric-data-policy: zero-storage-zero-logging`, `x-required-role: biometric-payments`, `x-payload-protection: JWS+JWE`).
- **BIAN Service Domain Ownership**: **Party Authentication & Payment Instrument Entitlement** (`identity-access/party-data-service`) resolves read-only instrument eligibility (`Retrieve` + idempotent lookup) with zero cross-domain synchronous DB writes; actual payment settlement remains isolated in the **Payment Initiation / Mediator** domain via Transactional Outbox + Temporal Saga once BioPay exits draft.
- **Scale & Rollback Controls**: Feature flag kill switch `opf.biopay.enabled` (`OPF_BIOPAY_DRAFT_ENABLED`) and bounded store cap `opf.biopay.max-items` (`OPF_BIOPAY_MAX_ITEMS`) configured through `PartyModuleProperties`.

## 4. Phased Migration Plan (Draft to Production)

1. **Phase 1 — Draft Stub & Role Verification (Current, OPF-69)**: Maintain standalone `v2.2-alpha1` OpenAPI 3.1 stub, fail-closed `biometric-payments` role gate, JWS+JWE verification, and zero-biometric invariants behind `OPF_BIOPAY_DRAFT_ENABLED`.
2. **Phase 2 — ICP Trust Anchor & HSM Key Management**: Bind ICP JWKS/PKI verification keys and LFI JWE decryption keys via Vault/KMS (replacing process-ephemeral sandbox keys) once Nebras publishes final `v2.2` trust anchors.
3. **Phase 3 — Rail Settlement Integration**: Connect resolved instrument tokens to Aani (`INSTANT_PAYMENTS`), Digital Dirham (`CBDC`), and Jaywan (`NATIONAL_CARD_SCHEME`) adapters via outbox-backed Temporal sagas with idempotent compensation.
4. **Phase 4 — Production Promotion & Staged Rollout**: Promote ratified contract paths into the primary production OpenAPI contract and roll out `1% -> 10% -> 100%` with automatic SLO rollback via `OPF_BIOPAY_DRAFT_ENABLED`.
