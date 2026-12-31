# OPF-77 Architectural Design Note: Project Aperta Cross-Border Open Finance Interoperability

- **Card / Feature:** `OPF-77` (`UC-OPF-BACKLOG` / `OPF-FS-BACKLOG` / `OPF-F-77`)
- **Published Source:** [CBUAE Annual Report 2025 — Project Aperta](https://centralbank.ae/en/news-and-publications/publications/cbuae-annual-reports/central-bank-annual-report-2025/) & BIS Innovation Hub Hong Kong Centre
- **Regulatory Status:** `ANNOUNCED_NO_PUBLIC_TECHNICAL_SPEC` *(prototype findings published; no public wire/OpenAPI technical specification ratified)*
- **Governing ADR:** [ADR-0017](../architecture_decisions/adr-0017-project-aperta-cross-border-interoperability-roadmap-v4.md)
- **Implementation Readiness Decision:** **Design Note & Governance Gate Only — Zero Cross-Border Wire Implementation Started**

---

## 1. Published Project Aperta Findings Summary

Project Aperta (led by the **BIS Innovation Hub Hong Kong Centre** with the **Central Bank of the UAE (CBUAE)**, **HKMA**, **UK FCA**, **Banco Central do Brasil**, **GLEIF**, and **ICC DSI**) demonstrates a neutral **"network of networks"** interoperability fabric linking domestic open finance ecosystems across jurisdictions without replacing domestic API standards:

1. **SME Cross-Border Data Portability & Account Opening:** Enables an SME customer in one participating jurisdiction (e.g., UAE) to permission verified corporate and account data sharing with a financial institution in another jurisdiction (e.g., Hong Kong or UK), eliminating redundant manual KYC/KYB document collection.
2. **International Trade Finance Lifecycle:** Connects permissioned shipping, invoice, letter-of-credit, and payment-initiation data across participating open finance hubs using ICC DSI and GLEIF organizational identity anchors.
3. **Organizational Digital Identity via GLEIF LEI / vLEI & OpenID Federation:** Uses cryptographic Legal Entity Identifiers (`LEI` / `vLEI`) alongside federated directory trust anchors so overseas institutions can verify legal entity standing and TPP accreditation across national trust frameworks.
4. **FAPI-Grade Cross-Network Trust Translation:** Translates metadata, trust assertions, and customer-permissioned scopes across bilateral/multilateral hub gateways while preserving national data-sovereignty and supervisory rules.

---

## 2. Cross-Border Differences Mapped to OPF V4 Extension Points

| Dimension | Domestic UAE Open Finance (Current OPF V4) | Project Aperta Cross-Border Difference | Target OPF V4 Hexagonal Extension Point | BIAN Service Domain & Transaction Rule |
|---|---|---|---|---|
| **1. Consent (`CONSENT`)** | Domestic CBUAE/Nebras single-jurisdiction consent (`Consent`, `ConsentManagementService`, `ConsentScopeEnforcementService`), local TTL (`opf.consent.default-ttl-minutes`), domestic scope tokens (`accounts`, `balances`, `transactions`, `payments`, `insurance`, `fx`), instant local revocation (`OF-J2-REVOKE`). | Dual-jurisdiction data-residency assertions (UAE PDPL / CBUAE cross-border transfer purpose codes), heterogeneous foreign hub scope taxonomies (UK FCA / HKMA / BCB), timezone/TTL skew across hubs, and federated cross-hub revocation propagation SLAs. | **Module:** `identity-access/party-data-service`<br>**Existing Inbound Ports:** `ManageConsentUseCase`, `EnforceConsentScopeUseCase`<br>**Planned Outbound Port (Spec-Gated):** `CrossBorderConsentFederationPort` translating foreign scope taxonomies & propagating revocations via Transactional Outbox without coupling domestic `ConsentRepositoryPort` schemas. | **BIAN Domain:** *Customer Agreement / Party Consent* Control Record (`Initiated -> Authorised -> Revoked / Expired`).<br>**Rule:** Local `@Transactional` inside `party-data-service` only; cross-hub revocation notified asynchronously via Outbox (`Notify`), never XA/2PC. |
| **2. Identity & Trust (`IDENTITY`)** | Domestic UAE Nebras Trust Framework Directory (`ManageTrustFrameworkDcrUseCase`, `TrustFrameworkDcrService`, `SoftwareStatementVerifierPort`), RFC 8705 mTLS thumbprint binding (`MtlsCertificateBindingValidator`), DPoP (`DpopProofValidator`), Nebras API Hub egress IP allowlist & C4 subject pinning (`OzoneConnectIpAllowlistFilter`, `OPF-141`), and five-family RBAC (`TPP`, `LFI`, `CUSTOMER`, `INTERNAL_OPERATOR`, `AGENT_FTE`). | Cross-directory trust federation (OpenID Federation entity statements across CBUAE, HKMA, FCA, and BCB directories), **GLEIF LEI / cryptographic vLEI** organizational credentials for SME KYB/AML, and bilateral hub-to-hub mTLS/egress trust anchors distinct from domestic Nebras C4 IPs. | **Module:** `identity-access/party-data-service`<br>**Existing Inbound/Outbound Ports:** `ManageTrustFrameworkDcrUseCase`, `SoftwareStatementVerifierPort`, `PrincipalResolverPort`<br>**Planned Outbound Port (Spec-Gated):** `VerifiableLeiTrustAnchorPort` & `OpenIdFederationTrustChainPort` composed behind `SoftwareStatementVerifierPort`, preserving `ApiSecurityConfig` five-family JWT/mTLS RBAC untouched. | **BIAN Domain:** *Party Authentication & Directory Entry* Control Record (`Execute`, `Retrieve`).<br>**Rule:** Read-only directory verification (`@Transactional(readOnly = true)`) + `REQUIRES_NEW` SHA-256 tamper-evident trust audit trail. |
| **3. Payment Initiation (`PAYMENT_INITIATION`)** | Domestic AED PISP consent binding (`BindPaymentInitiationConsentUseCase`, `PaymentInitiationConsentBindingService`), VRP caps (`ManageVrpBillingUseCase`), single-LFI FX remittance quotes with HITL threshold (`ManageFxRemittanceUseCase`), `mediator-layer` Transactional Outbox (`PersistPaymentCommandUseCase`), and `anti-corruption-layer` BaaS payment submission (`SubmitProviderPaymentUseCase`). | Cross-border multi-currency quote locking & expiry across two jurisdictions, heterogeneous clearing rails & cut-off windows, ISO 20022 cross-border remittance/trade-finance purpose & sanctions metadata, FX settlement finality asymmetry, and cross-border refund/return compensation. | **Modules:** `identity-access/party-data-service` -> `mediator-layer` -> `anti-corruption-layer`<br>**Existing Ports:** `BindPaymentInitiationConsentUseCase`, `ManageFxRemittanceUseCase`, `PersistPaymentCommandUseCase`, `SubmitProviderPaymentUseCase` (`BaaSProviderPaymentPort`)<br>**Planned Extension (Spec-Gated):** Cross-border payment intent metadata envelope emitted to `mediator-layer` Transactional Outbox and orchestrated by a Temporal Saga with idempotent FX/ledger compensating reversal (`Reverse`) into `BaaSProviderPaymentPort`. | **BIAN Domains:** *Payment Initiation* -> *Payment Order* -> *Correspondent / FX Execution* Control Records (`Initiated -> Booked -> Settled -> Reversed`).<br>**Rule:** One local transaction per domain (`READ_COMMITTED` + `@Version` optimistic lock); zero synchronous cross-domain REST calls inside an open transaction; mandatory `Idempotency-Key` + compensating Saga step. |

---

## 3. Fail-Closed Specification-Before-Implementation Gate

Because neither CBUAE/Nebras nor BIS Innovation Hub has published a normative public technical specification for Project Aperta:

1. **Configuration Gate (`PartyModuleProperties.ApertaRoadmap`):**
   - `opf.aperta-roadmap.specification-status` defaults to `ANNOUNCED_NO_PUBLIC_TECHNICAL_SPEC`.
   - `opf.aperta-roadmap.implementation-enabled` defaults to `false`.
   - Setting `implementation-enabled=true` without `specification-status=RATIFIED_PUBLIC_TECHNICAL_SPEC`, a valid `https://` `public-specification-uri`, and a 64-character hex `public-specification-sha256` causes **immediate startup failure** (`BindValidationException`) in the single validated configuration loader.
2. **Refinement Readiness Gate (`ApertaInteroperabilityRoadmapService#evaluateRefinement`):**
   - When `OPF-77` or any follow-up Aperta card is refined with `requestImplementationStart=true` while no ratified public specification is configured, the service rejects the request fail-closed (`409 Conflict`, `SPECIFICATION_REQUIRED_BEFORE_IMPLEMENTATION`) and records a tamper-evident SHA-256 hash-chained `BLOCKED` audit entry.
   - Even after a future public specification is ratified, `evaluateRefinement` requires both a matching specification URI/SHA-256 digest and a registered design note covering `CONSENT`, `IDENTITY`, and `PAYMENT_INITIATION` (`DESIGN_NOTE_REQUIRED_BEFORE_IMPLEMENTATION` otherwise).
3. **Prerequisites Before Lifting the Gate (Future Wave):**
   - Official CBUAE / Nebras Open Finance Standards release publishing the Project Aperta cross-border OpenAPI & federation profile.
   - Cryptographic SHA-256 digest of the ratified specification pinned in environment config and reviewed in a superseding ADR.
   - Human Gate A & Gate B sign-off by Business, Technology, and Security Architects.
