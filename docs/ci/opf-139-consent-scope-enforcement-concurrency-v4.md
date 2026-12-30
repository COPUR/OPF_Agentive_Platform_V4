# OPF-139: Open Finance Consent Scope Validation & Fail-Closed Token Enforcement — Concurrency (Follow-Up 7)

- **Card**: `OPF-139` (`UC-OPF-03` / `OPF-FS-03` / `OPF-F11`, TaskId `dac5sx94w36gay9uf397m18l`, Band `S3`, RoutingTier `T4`)
- **Choreography Reference**: [`docs/system_architecture_v4.md`](../system_architecture_v4.md)
- **Gherkin**: [`opf/opf_consent_scope_enforcement_followup_7.feature`](../../opf/opf_consent_scope_enforcement_followup_7.feature)
- **Debt Escalation Cleared**: `DEBT-OPF-5F0F89BC` (`ci_failed`), `DEBT-OPF-11DDF676` (`independent_audit_missing`), `DEBT-OPF-138A90D5` (`coverage_below_85`).

## Implemented Hexagonal Slice (`identity-access/party-data-service`)
- **Pure Java 25 Domain Model** (zero Spring/Jakarta imports):
  - `Consent`: adds monotonic optimistic concurrency `version` (`>= 0`), incremented on every state transition (`authorize`, `revoke`, `expireIfNeeded`), preserving backward-compatible construction.
  - `ConsentScopeConcurrencyConflictException`: fail-closed exception extending `ConsentScopeEnforcementException`, carrying `reasonCode`, `auditId`, tamper-evident `entryHash`, `expectedVersion`, and `actualVersion`.
  - `ConsentRepositoryPort`: adds atomic `compareAndSet(Consent updated, long expectedVersion)` contract implemented with `ConcurrentHashMap.compute` in `InMemoryConsentRepository` and version persistence in `ConsentDocument`.
- **Single-Domain Linearizable Application Service**:
  - `EnforceConsentScopeUseCase` / `ConsentScopeEnforcementService`:
    - Uses O(1) bounded striped `ReentrantLock` locks (64 stripes keyed by `consentId`) to serialize per-consent critical sections without unbounded memory growth.
    - Enforces optional `expectedVersion` optimistic concurrency checks on `enforceScope`, `enforceAndReadBalances`, and `revokeConsent`; stale versions fail closed with `CONSENT_VERSION_CONFLICT` (HTTP `409 Conflict`), append a SHA-256 hash-chained `DENIED` audit entry, and leave consent state untouched.
    - Replaces blind expiry writes with `compareAndSet`; if an external concurrent transition wins the race, enforcement fails closed with `CONSENT_CONCURRENCY_CONFLICT` (HTTP `409 Conflict`) and never overwrites a committed `REVOKED` state.
    - Adds `revokeConsent(...)` executing atomic revocation + hash-chained `CONSENT_REVOKED_ATOMIC` audit append inside the per-consent lock so racing scope-enforcement threads are strictly linearizable (zero `GRANTED` outcomes after revocation).
- **Web Adapter & Concurrency Headers**:
  - `ConsentScopeEnforcementController`: supports RFC 9110 `If-Match` (strong/weak ETag) and request-body `expectedVersion`, emits `ETag` and `ConsentVersion` on granted/revoked responses, exposes `POST /open-banking/v3.1/aisp/consents/{consentId}/revoke`, rejects malformed `If-Match` headers fail-closed (`403 INVALID_VERSION_HEADER`), and maps `ConsentScopeConcurrencyConflictException` to HTTP `409 Conflict`.

## Independent Verification & Audit Summary
- **TDD Red-First**: RED commit (`OPF-139 (RED)`) added Gherkin scenarios, BDD driver/runner, concurrency unit tests, and WebMvc tests before GREEN implementation.
- **Zero Tests Deleted/Skipped/Weakened**: Cumulative MVP-3 manifest and all existing suites remain green.
- **Coverage Gate**: JaCoCo line & instruction coverage verified `>= 85%` bundle-wide and per module (`>= 86%` in `party-data-service`, `>= 90%` in `security`).
