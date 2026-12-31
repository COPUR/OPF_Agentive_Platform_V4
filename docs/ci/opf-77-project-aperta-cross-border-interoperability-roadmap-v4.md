# OPF-77: [UAE-OF] Project Aperta Cross-Border Open Finance Interoperability (Roadmap)

- **Card:** `OPF-77` (`UC-OPF-BACKLOG` / `OPF-FS-BACKLOG` / `OPF-F-77`, TaskId `mlnhtr1r4x91ehud2koctpta`, Band `S3`, RoutingTier `T1`)
- **Published Source:** CBUAE Annual Report 2025 & BIS Innovation Hub — [Project Aperta: cross-border open finance interoperability](https://centralbank.ae/en/news-and-publications/publications/cbuae-annual-reports/central-bank-annual-report-2025/) *(status: announced)*
- **Gherkin Specification:** [`features/backlog/opf_77.feature`](../../features/backlog/opf_77.feature)
- **Architectural Design Note:** [`docs/architecture/opf-77-project-aperta-cross-border-interoperability-design-note-v4.md`](../architecture/opf-77-project-aperta-cross-border-interoperability-design-note-v4.md)
- **ADR:** [`docs/architecture_decisions/adr-0017-project-aperta-cross-border-interoperability-roadmap-v4.md`](../architecture_decisions/adr-0017-project-aperta-cross-border-interoperability-roadmap-v4.md)
- **Functional Size (COSMIC / ISO 19761):** `8 CFP` (`2 E + 3 R + 1 W + 2 X`; `FP1` Card intake and specification `3 CFP`, `FP2` Change implementation and verification `5 CFP`; `3 SP`)

---

## 1. AIDLC & BDAT Phase Traceability

### Inception
- **I1 Intention:** Synthesize published BIS Innovation Hub and CBUAE Project Aperta findings into a verified OPF V4 cross-border interoperability design note mapping **Consent**, **Identity**, and **Payment Initiation** differences to concrete hexagonal extension points, while enforcing a fail-closed specification-before-implementation gate so no cross-border wire protocol implementation starts without a ratified public technical specification.
- **I2 Requirements & Vision:**
  1. Map cross-border consent, identity (GLEIF LEI/vLEI, OpenID Federation), and payment-initiation differences to OPF extension points and BIAN Service Domain Control Records.
  2. Guarantee fail-closed rejection whenever card refinement or runtime configuration attempts to enable cross-border protocol implementation while no public technical specification exists.
- **I3 Business Architecture (BDAT Business View):** Aligns CBUAE Open Finance roadmap tracking (`UC-OPF-BACKLOG` / `OPF-F-77`) across participating Aperta jurisdictions (`AE-CBUAE`, `HK-HKMA`, `GB-FCA`, `BR-BCB`) for SME cross-border onboarding and trade-finance workflows without disrupting live domestic UAE Nebras journeys (`OF-J1`..`OF-J5`, `OF-04`, `OF-21`, `OPF-141`).
- **I4 Data Architecture (BDAT Data View):** Pure Java 25 immutable domain records (`ApertaExtensionDimension`, `ApertaSpecificationStatus`, `ApertaExtensionMapping`, `ApertaRoadmapPolicy`, `ApertaDesignNoteCommand`, `ApertaDesignNote`, `ApertaRefinementCommand`, `ApertaImplementationReadinessDecision`, `ApertaRoadmapAuditRecord`) with SHA-256 payload fingerprinting for idempotency and append-only SHA-256 hash-chained audit records (`GENESIS_HASH` root). Zero customer PII or secrets persisted.
- **I5 Application Architecture (BDAT Application View):** Hexagonal inbound port `ManageApertaInteroperabilityRoadmapUseCase`, pure Java 25 application service `ApertaInteroperabilityRoadmapService`, outbound ports `ApertaDesignNoteStorePort` and `ApertaRoadmapAuditPort`, and RBAC-protected internal governance endpoints (`POST/GET /internal/sca/roadmap/aperta/design-notes`, `POST /internal/sca/roadmap/aperta/refinement-check`, `GET /internal/sca/roadmap/aperta/audit-trail`).
- **I6 Technology Architecture (BDAT Technology View):** Java 25 LTS (`--release 25`), Spring Boot `4.2.1`, single validated configuration loader `PartyModuleProperties.ApertaRoadmap` (`opf.aperta-roadmap.*`), and stateless OAuth2 + RFC 8705 mTLS resource-server protection via `ApiSecurityConfig` (`/internal/sca/**`).
- **I7 Opportunities & ADR:** Recorded in [ADR-0017](../architecture_decisions/adr-0017-project-aperta-cross-border-interoperability-roadmap-v4.md).
- **I8 Gherkin / SDD-BDD Specification:** Recorded in [`features/backlog/opf_77.feature`](../../features/backlog/opf_77.feature) (`8` executable scenarios).

### Construction
- **C1 Spec-Driven Red-First TDD:**
  - **RED Commit (`3637ea3`):** Committed `features/backlog/opf_77.feature`, `Opf77ProjectApertaRoadmapCucumberRunnerTest`, `Opf77ProjectApertaRoadmapStepDefinitions`, `ApertaInteroperabilityRoadmapServiceTest`, and `ApertaInteroperabilityRoadmapWebMvcTest` and verified compilation/test failure prior to writing production code.
  - **GREEN Commit:** Implemented pure Java 25 domain/application slice, in-memory store & SHA-256 hash-chained audit adapters, `ApertaInteroperabilityRoadmapController`, `PartyModuleProperties.ApertaRoadmap`, OpenAPI 3.1 contract paths/schemas, STRIDE update, architectural design note, and ADR-0017. Zero inherited tests deleted, skipped, or weakened.
- **C2 Quality, Coverage & I/O Budget Gates:**
  - JaCoCo bundle coverage `>= 85%` (module gate `>= 86%`, security package gate `>= 90%` LINE & INSTRUCTION).
  - Bounded queries (`opf.aperta-roadmap.max-items <= 500`), `< 250 ms` latency budget, and zero filesystem scans (`Files.walk` / `Files.list` / `java.io.File` verified absent).
  - Five-family RBAC enforced (`INTERNAL_OPERATOR`, `LFI`, `AGENT_FTE` permitted; `401` unauthenticated, `403` `TPP`/`CUSTOMER`).

### Operations
- **O1 Staged Rollout & Fail-Closed Rollback:** Controlled via Twelve-Factor environment variables `OPF_APERTA_ROADMAP_ENABLED` (`true`), `OPF_APERTA_SPECIFICATION_STATUS` (`ANNOUNCED_NO_PUBLIC_TECHNICAL_SPEC`), `OPF_APERTA_IMPLEMENTATION_ENABLED` (`false`), `OPF_APERTA_PUBLIC_SPEC_URI`, `OPF_APERTA_PUBLIC_SPEC_SHA256`, `OPF_APERTA_JURISDICTIONS`, and `OPF_APERTA_MAX_ITEMS`.
- **O2 Monitoring & Audit Verification:** `GET /internal/sca/roadmap/aperta/audit-trail` exposes `chainVerified` and `X-Audit-Chain-Hash` head digest for continuous governance verification.
- **O3 Change Governance & Gate B:** CAB/ARB evidence pack (`scripts/generate_cab_arb_pack.py`) verifies ADR-0017; PR opened against `master` awaiting human Gate B review (zero merge/approve/deploy).

---

## 2. Twelve-Factor Compliance Table

| Factor | Status | Evidence |
|---|---|---|
| I. Codebase | PASS | Single `COPUR/OPF_Agentive_Platform_V4` codebase; roadmap policy controlled via `OPF_APERTA_*` config with zero env-specific branches |
| II. Dependencies | PASS | Zero new Maven or npm dependencies introduced; Java 25 LTS & Spring Boot `4.2.1` locked |
| III. Config | PASS | All `opf.aperta-roadmap.*` settings externalized via `OPF_APERTA_*` env placeholders in `application.yml` and validated in `PartyModuleProperties` |
| IV. Backing services | PASS | MongoDB and OTLP remain externalized attached resources via `${MONGODB_URI}` and `${OTEL_EXPORTER_OTLP_ENDPOINT}` |
| V. Build, release, run | PASS | Immutable Maven artifact paired with externalized environment configuration |
| VI. Processes | PASS | Stateless Spring Security filter chain (`SessionCreationPolicy.STATELESS`) |
| VII. Port binding | PASS | Binds `${SERVER_PORT:8081}` with `server.request.header.forwarded.strategy: framework` |
| VIII. Concurrency | PASS | Java 25 virtual threads (`spring.threads.virtual.enabled: true`) and thread-safe hash-chained audit ledger |
| IX. Disposability | PASS | Graceful shutdown (`30s`) and idempotent `Idempotency-Key` design-note registration |
| X. Dev/prod parity | PASS | Identical `ApertaInteroperabilityRoadmapService` and `PartyModuleProperties` startup validation across all environments |
| XI. Logs | PASS | Unbuffered structured console stdout logging with W3C `traceId`/`spanId`; zero local log files |
| XII. Admin processes | PASS | Design-note registration and refinement readiness checks execute via authenticated idempotent internal API endpoints |
