# ADR-0017: Project Aperta Cross-Border Open Finance Interoperability Roadmap & Specification Gate

- **Status:** Accepted
- **Date:** 2027-01-01
- **Owner and Approvers:** OPF Chief, Business Architect, Technology Architect, Security Architect (Human Accountable at Gate A & Gate B)
- **Card / Traceability:** `OPF-77` (`UC-OPF-BACKLOG` / `OPF-FS-BACKLOG` / `OPF-F-77`)
- **Published Source:** CBUAE Annual Report 2025 & BIS Innovation Hub Hong Kong Centre — [Project Aperta: cross-border open finance interoperability](https://centralbank.ae/en/news-and-publications/publications/cbuae-annual-reports/central-bank-annual-report-2025/) *(status: announced; no ratified public wire/technical specification)*

## Context

Project Aperta is a collaborative BIS Innovation Hub (Hong Kong Centre) initiative with participation from the **Central Bank of the UAE (CBUAE)**, **Hong Kong Monetary Authority (HKMA)**, **UK Financial Conduct Authority (FCA)**, **Banco Central do Brasil (BCB)**, **GLEIF**, and **ICC Digital Standards Initiative (DSI)**. It prototypes a neutral **"network of networks"** interoperability layer connecting domestic open finance frameworks across borders without forcing jurisdictions to replace their localized open finance standards.

Published findings highlight three primary architectural divergence planes between domestic UAE Nebras Open Finance (`v2.1` / `v2.2`) and cross-border partner ecosystems:
1. **Cross-Border Consent (`CONSENT`):** Domestic consent models differ in purpose taxonomy, re-authentication cadence, data-residency assertions, and revocation SLAs across CBUAE Nebras, UK Open Banking, HKMA IADS, and Brazil Open Finance.
2. **Cross-Border Identity & Trust (`IDENTITY`):** Domestic TPPs rely on national Trust Framework Directories and Software Statement Assertions (SSAs), whereas Project Aperta leverages **GLEIF Legal Entity Identifiers (LEI / cryptographic vLEI)** for automated SME KYC/KYB and **OpenID Federation** trust chains across national directories.
3. **Cross-Border Payment Initiation (`PAYMENT_INITIATION`):** Domestic PISP/VRP flows settle in local currency (`AED`) over domestic rails, whereas cross-border trade-finance and SME account-to-account flows introduce FX quote locking, multi-currency ISO 20022 settlement windows, correspondent/interoperability clearing finality, and cross-jurisdiction AML screening.

Crucially, Project Aperta is currently at **announced / prototype** status: **no public technical specification (OpenAPI, FAPI federation profile, or wire-level message schema) has been published by CBUAE or BIS**. Prematurely building speculative cross-border wire adapters would create unverified protocol debt and regulatory compliance drift.

## Options Considered

1. **Speculative Cross-Border Wire Implementation Now (Rejected):** Guess wire schemas for OpenID Federation, vLEI presentation, and cross-border PISP payloads ahead of CBUAE/Nebras publication. Violates card acceptance criterion *"Given no public technical specification exists, When the card is refined, Then no implementation is started without a specification"*.
2. **Markdown-Only Note With Zero Executable Governance Gate (Rejected):** Produces static prose that can drift from OPF extension points and provides no runtime/startup guard preventing accidental enablement or unverified refinement of cross-border execution.
3. **Hexagonal Extension-Point Design Note + Enforced Specification-Before-Implementation Gate (Chosen):**
   - Publish a comprehensive architectural design note ([`docs/architecture/opf-77-project-aperta-cross-border-interoperability-design-note-v4.md`](../architecture/opf-77-project-aperta-cross-border-interoperability-design-note-v4.md)) mapping cross-border **Consent**, **Identity**, and **Payment Initiation** differences to concrete OPF V4 ports, use cases, and BIAN Service Domain Control Records.
   - Enforce an executable hexagonal roadmap governance slice (`ManageApertaInteroperabilityRoadmapUseCase` / `ApertaInteroperabilityRoadmapService`) and single validated configuration loader (`PartyModuleProperties.ApertaRoadmap` under `opf.aperta-roadmap.*`) that:
     - Validates and records idempotent design notes requiring complete `CONSENT`, `IDENTITY`, and `PAYMENT_INITIATION` extension-point mappings with an append-only SHA-256 hash-chained audit trail.
     - Fails closed (`409 SPECIFICATION_REQUIRED_BEFORE_IMPLEMENTATION` at runtime; `BindValidationException` at startup) whenever cross-border runtime implementation is requested while `specification-status=ANNOUNCED_NO_PUBLIC_TECHNICAL_SPEC` or without an HTTPS public specification URI and 64-hex SHA-256 digest.

## Decision

Adopt **Option 3**:
1. Record the canonical cross-border extension-point mapping across:
   - **Consent Extension Point:** `identity-access/party-data-service` (`ManageConsentUseCase`, `EnforceConsentScopeUseCase`, future outbound `CrossBorderConsentFederationPort` keeping domestic `ConsentRepositoryPort` isolated — BIAN *Customer Agreement / Consent* Control Record).
   - **Identity Extension Point:** `identity-access/party-data-service` (`ManageTrustFrameworkDcrUseCase`, `SoftwareStatementVerifierPort`, future outbound `VerifiableLeiTrustAnchorPort` for GLEIF LEI/vLEI & OpenID Federation — BIAN *Party Authentication & Directory Entry* Control Record).
   - **Payment Initiation Extension Point:** `identity-access/party-data-service` (`BindPaymentInitiationConsentUseCase`, `ManageFxRemittanceUseCase`) coordinated via `mediator-layer` Transactional Outbox (`PersistPaymentCommandUseCase`) and Temporal compensating Saga into `anti-corruption-layer` (`SubmitProviderPaymentUseCase` / `BaaSProviderPaymentPort` — BIAN *Payment Initiation & Payment Order* Control Records).
2. Lock `opf.aperta-roadmap.specification-status=ANNOUNCED_NO_PUBLIC_TECHNICAL_SPEC` and `opf.aperta-roadmap.implementation-enabled=false` by default in `PartyModuleProperties`, blocking any cross-border runtime protocol implementation until CBUAE/Nebras publishes and ratifies a public technical specification.

## Consequences

- **Positive:** Fulfils both OPF-77 Gherkin acceptance criteria deterministically; preserves existing domestic UAE Open Finance (`OF-J1`..`OF-J5`, `OF-04`, `OF-21`, `OPF-141`) contracts untouched; establishes clear hexagonal extension seams and BIAN domain boundaries ready for future specification ratification.
- **Trade-offs:** Cross-border runtime execution remains intentionally locked (`409 Conflict` / startup fail-fast) until an official CBUAE/BIS technical specification URI and SHA-256 digest are ratified and approved via Gate A/B.

## Security, Compliance, Resilience, and Data Impacts

- **Security & RBAC:** `/internal/sca/roadmap/aperta/**` is protected by `ApiSecurityConfig` (`InternalBearerAuth` + RFC 8705 mTLS binding, restricted to `INTERNAL_OPERATOR`, `LFI`, and `AGENT_FTE`; `401` unauthenticated, `403` `TPP`/`CUSTOMER`).
- **Compliance & Data Sovereignty:** Zero cross-border PII or banking data leaves the UAE LFI boundary while `specificationStatus` is `ANNOUNCED_NO_PUBLIC_TECHNICAL_SPEC`; audit records store SHA-256 hash chains with zero raw secrets or customer PII.
- **Resilience & I/O Budgets:** Bounded in-memory queries (`max-items <= 500`), `< 250 ms` p95 budget, and zero filesystem scans (`Files.walk` / `Files.list` / `java.io.File` absent).

## Test and CI Evidence

- Gherkin feature: [`features/backlog/opf_77.feature`](../../features/backlog/opf_77.feature)
- Executable BDD runner & steps: `Opf77ProjectApertaRoadmapCucumberRunnerTest`, `Opf77ProjectApertaRoadmapStepDefinitions`
- Unit, concurrency, config fail-fast & I/O budget tests: `ApertaInteroperabilityRoadmapServiceTest`
- WebMvc HTTP RBAC & specification-gate tests: `ApertaInteroperabilityRoadmapWebMvcTest`

## Documentation and Traceability Links

- [HLD](../hld_document_v4.md) | [LLD](../lld_document_v4.md) | [Business Context & Regulations](../business_context_and_regulations_v4.md)
- [Project Aperta Architectural Design Note](../architecture/opf-77-project-aperta-cross-border-interoperability-design-note-v4.md)
- [STRIDE Threat Model](../security/stride-threat-model-v4.md)
- [OpenAPI 3.1 Contract](../api/opf-agentive-platform-v4-api-contract-v0.1.0-openapi-3.1.yaml)
- [OPF-77 AIDLC & CI Evidence](../ci/opf-77-project-aperta-cross-border-interoperability-roadmap-v4.md)
