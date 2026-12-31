# OPF-71 Ozone Connect v2.1 Consent Events & Actions Evidence

- **Card**: `OPF-71` (`[UAE-OF] Consent events and actions (Ozone Connect validate, augment, post/patch events)`)
- **Use Case / Feature**: `UC-OPF-BACKLOG` / `OPF-FS-BACKLOG` / `OPF-F-71`
- **Gherkin Specification**: [opf_71.feature](../../features/backlog/opf_71.feature) (`@OPF-71 @UC-OPF-BACKLOG @OPF-FS-BACKLOG @OPF-F-71 @kaneo-backlog @mvp3`)
- **Owner**: Identity, Consent & Open Finance Architecture Lead
- **Debt Addressed**: `DEBT-OPF-5F0F89BC` (`gate_b:ci_failed`), `DEBT-OPF-11DDF676` (`gate_b:independent_audit_missing`), `DEBT-OPF-138A90D5` (`gate_b:coverage_below_85`)

## 1. BIAN Service Domain & Ozone Connect v2.1 Mapping

Implemented inside the **Customer Access Entitlement & Consent Lifecycle** bounded context (`identity-access/party-data-service`) with pure Java 25 domain records, explicit Control Record state transitions, idempotent event deduplication, and atomic internal outbox emission on **`evt.of.consent.v1`**:

| Endpoint | HTTP Method | BIAN Action Term | Behaviour & Invariants |
|---|---|---|---|
| `/consent/action/validate` | `POST` | Request | Accepts supported `ACCOUNT_ACCESS`, `PAYMENT_INITIATION`, `VRP`, `INSURANCE`, `FX` consents (`200 ACCEPTED`); rejects unsupported types, unsupported permissions, expired TTL, or unsupported currencies with clear reason codes (`422 REJECTED`). |
| `/consent/action/augment` | `POST` | Update | Validates consent policy, attaches LFI account bindings and metadata (`ozoneConnectVersion=v2.1`), enforces `Idempotency-Key` replay & `409 CONSENT_EVENT_IDEMPOTENCY_CONFLICT`. |
| `/consent/event` | `POST` | Execute / Notify | Processes `CREATED`, `AUTHORISED`, `REJECTED`, `EXPIRED`, `REVOKED` notifications; synchronises core `ConsentRepositoryPort`; deduplicates identical `eventId` replays (`duplicate=true`, `0` duplicate outbox events) and rejects conflicting payloads (`409 CONSENT_EVENT_DUPLICATE_CONFLICT`); atomically writes `evt.of.consent.v1` outbox event. |
| `/consent/event/{consentId}` | `PATCH` | Control / Notify | Applies partial lifecycle/expiry/reason patches enforcing explicit legal transitions (`CREATED -> AUTHORISED\|REJECTED\|EXPIRED\|REVOKED`, `AUTHORISED -> EXPIRED\|REVOKED`; terminal states reject `409 CONSENT_EVENT_INVALID_TRANSITION` with zero outbox writes); deduplicated by `eventId`. |
| `/consent/event/{consentId}` | `GET` | Retrieve | Read-only retrieval of current local consent lifecycle record (`200` / `404`). |
| `/consent/events/outbox` | `GET` | Retrieve | Bounded read-only listing of internal `evt.of.consent.v1` outbox events (`limit <= OPF_CONSENT_EVENTS_MAX_ITEMS`). |

## 2. Security, Scale & OpenAPI 3.1 Contract Parity

- **Resource-Server Security Gate** ([ApiSecurityConfig.java](../../identity-access/party-data-service/src/main/java/com/xbank/opf/party/infrastructure/config/security/ApiSecurityConfig.java)): `/consent/**` requires `aud=opf-internal-api`, internal/LFI identity types (`LFI`, `INTERNAL_OPERATOR`, `AGENT_FTE`), `SCOPE_internal:consent.events`, and client/mTLS confirmation binding; unauthenticated (`401`) and `TPP` (`403`) callers fail closed.
- **Scale & Rollback Controls** ([PartyModuleProperties.java](../../identity-access/party-data-service/src/main/java/com/xbank/opf/party/infrastructure/config/PartyModuleProperties.java), [application.yml](../../identity-access/party-data-service/src/main/resources/application.yml)):
  - Kill switch `opf.consent-events.enabled: ${OPF_CONSENT_EVENTS_ENABLED:true}` (`503 CONSENT_EVENTS_FEATURE_DISABLED` when `false`).
  - Bounded store & outbox cap `opf.consent-events.max-items: ${OPF_CONSENT_EVENTS_MAX_ITEMS:50}` (`422 CONSENT_EVENTS_LIMIT_EXCEEDED` / bounded outbox page).
  - Verified by `ConsentEventsIoBudgetTest` (`<= 250 ms` latency budget, zero filesystem scans on request hot paths).
- **OpenAPI 3.1 Contract Parity**: All 5 paths / 6 operations and schemas added to [opf-agentive-platform-v4-api-contract-v0.1.0-openapi-3.1.yaml](../api/opf-agentive-platform-v4-api-contract-v0.1.0-openapi-3.1.yaml) (`paths=50, operations=58, refs=131`, verified against Spring `RequestMappingHandlerMapping` in `OzoneConnectConsentEventsControllerWebMvcTest`).

## 3. RED-First TDD, Regression & JaCoCo Coverage Evidence

- **RED Commit**: `44f807b` verified failing before GREEN implementation.
- **Surefire Results**: `249` tests run, `0` failures, `0` errors, `0` skipped; cumulative `MVP-3.manifest` PASS (`verify` + `-Dgroups="mvp|mvp2|mvp3"`).
- **JaCoCo Coverage (`identity-access/party-data-service`, gate >= 86%)**:
  - Bundle: **`LINE = 91.96%` (`4620/5024`)**, **`INSTRUCTION = 91.39%` (`23406/25612`)**
  - `OzoneConnectConsentEventsService`: **`97.44%` LINE (`152/156`), `97.64%` INSTRUCTION (`829/849`)**
  - `OzoneConnectConsentEventsController`: **`96.23%` LINE (`51/53`), `98.19%` INSTRUCTION (`163/166`)**
  - `InMemoryConsentEventsAdapter`, `ConsentLifecycleOutboxEvent`, `ConsentActionValidationResult`, `ConsentLifecycleEventResult`, `ConsentEventException`: **`100.00%` LINE & INSTRUCTION**
  - `ConsentLifecycleState`, `ConsentEventRecord`, `ConsentActionAugmentResult`: **`100.00%` LINE**
- **Policy & Secret Scans**: All 13 repo policy validators PASS, hexagonal domain purity `0` violations, `gitleaks` `0` leaks.

## 4. Twelve-Factor App Compliance Table

| Factor | Status | Evidence |
|---|---|---|
| I. Codebase | PASS | Single repository (`COPUR/OPF_Agentive_Platform_V4`); identical build artifact across environments. |
| II. Dependencies | PASS | Java 25 LTS (`--release 25`), Spring Boot 4.2.1; zero new dependencies added (`validate_java_lts_boot4.py` PASS). |
| III. Config | PASS | `OPF_CONSENT_EVENTS_ENABLED` and `OPF_CONSENT_EVENTS_MAX_ITEMS` loaded solely through `PartyModuleProperties` (`validate_service_capacity_12factor.py` PASS). |
| IV. Backing services | PASS | Consent and event/outbox storage isolated behind pure domain outbound ports (`ConsentRepositoryPort`, `ConsentEventsRepositoryPort`). |
| V. Build, release, run | PASS | Standard immutable Maven JAR build; runtime toggles strictly via env vars. |
| VI. Processes | PASS | Stateless REST controllers; zero local filesystem access (`ConsentEventsIoBudgetTest` verified). |
| VII. Port binding | PASS | Bound via Spring Boot `${SERVER_PORT:8081}` with forwarded header strategy `framework`. |
| VIII. Concurrency | PASS | Thread-safe `ConcurrentHashMap` / `CopyOnWriteArrayList` adapters with bounded `OPF_CONSENT_EVENTS_MAX_ITEMS` limits. |
| IX. Disposability | PASS | Graceful shutdown (`30s` phase timeout); idempotent `eventId` deduplication and `Idempotency-Key` replay safety. |
| X. Dev/prod parity | PASS | Exact Spring Security FAPI 2.0 resource-server filter chain and `evt.of.consent.v1` outbox schema used in local and cloud deployments. |
| XI. Logs | PASS | Structured stdout console logging only (`validate_service_capacity_12factor.py` PASS, `gitleaks` clean). |
| XII. Admin processes | PASS | Zero admin migration/reset HTTP endpoints; outbox inspection is strictly bounded read-only. |
