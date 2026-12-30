# OPF-136: Open Finance Payment Initiation Consent Binding & Replay Protection — Audit Trail (Follow-Up 4)

- **Card**: `OPF-136` (`UC-OPF-03` / `OPF-FS-03` / `OPF-F11`, TaskId `olfzn5u1evpcqr8wkffoqgbe`, Band `S3`, RoutingTier `T4`)
- **Choreography Reference**: [`docs/system_architecture_v4.md`](../system_architecture_v4.md)
- **Gherkin**: [`opf/opf_payment_initiation_consent_binding_followup_4.feature`](../../opf/opf_payment_initiation_consent_binding_followup_4.feature)
- **Functional Size (COSMIC / ISO 19761)**: `9 CFP` (`FP1` Payment consent binding verification `5 CFP`, `FP2` Consent replay rejection and audit `4 CFP`).
- **Debt Clearance**: `DEBT-OPF-5F0F89BC` (CI green), `DEBT-OPF-11DDF676` (tamper-evident independent audit trail & verification), `DEBT-OPF-138A90D5` (bundle and per-module JaCoCo coverage >= 85%).

## Implemented Hexagonal Slice (`identity-access/party-data-service`)
- **Pure Java 25 Domain Model** (zero Spring/Jakarta/Persistence imports):
  - `PaymentConsentBindingAuditRecord`: upgraded to an immutable **SHA-256 hash-chained compliance audit record** carrying monotonic `sequence` (`>= 1`), `paymentId`, explicit state transition fields (`fromState`, `toState`, `isStatePreserved()`), `previousHash` (rooted at 64-zero `GENESIS_HASH`), `entryHash`, and cryptographic `verifyIntegrity(expectedPreviousHash)` verification.
  - `PaymentInitiationReceipt`: extended with `auditSequence` and `auditHash`, plus `withAuditEvidence(auditId, auditSequence, auditHash)` and `asIdempotentReplay(replayAuditId, replayAuditSequence, replayAuditHash)` projections preserving original `paymentId` and `initiatedAt`.
  - `PaymentConsentBindingException`: fail-closed exception carrying `reasonCode`, `auditId`, tamper-evident `entryHash`, and `conflict` classification (`409 Conflict` vs `403 Forbidden`).
- **Append-Only Hash-Chained Outbound Port & Single-Domain Application Service**:
  - `PaymentConsentBindingAuditPort` / `InMemoryPaymentConsentBindingAuditAdapter`: synchronized append-only SHA-256 hash chain supporting `append(...)`, `record(...)`, `findByConsentId(consentId)`, `findByIdempotencyKey(idempotencyKey)`, `findAll()`, and end-to-end `verifyChainIntegrity()`.
  - `BindPaymentInitiationConsentUseCase` / `PaymentInitiationConsentBindingService`: records explicit state transitions on every payment binding attempt — `AUTHORISED -> CONSUMED` (`GRANTED`), `CONSUMED -> CONSUMED` (`IDEMPOTENT_REPLAY`), and state-preserving `fromState == toState` transitions on every fail-closed `DENIED` / `409` / `403` outcome (`CONSUMED`, `EXPIRED`, `REVOKED`, `AWAITING_AUTHORISATION`, `AUTHORISED`, `UNKNOWN`) — and exposes `getAuditTrail(consentId)`, `getAuditTrailByIdempotencyKey(idempotencyKey)`, and `verifyAuditIntegrity()`.
- **Web & Security Adapters**:
  - `PaymentInitiationBindingController`:
    - `POST /open-banking/v3.1/pisp/consents/{consentId}/payments`: emits `X-Audit-Chain-Hash` response header and returns `auditSequence` and `auditHash` on `201 Created` / `200 OK`, and `X-Audit-Chain-Hash` + `auditHash` on `403 Forbidden` / `409 Conflict`.
    - `GET /open-banking/v3.1/pisp/consents/{consentId}/audit-trail` (optional `?idempotencyKey=` filter): secured under `/open-banking/v3.1/pisp/**` via `openFinanceVrpManager` in `ApiSecurityConfig`, returning `chainVerified`, `count`, ordered `entries`, and `X-Audit-Chain-Hash` head pointer (`GENESIS_HASH` when empty).

## Verification & Coverage Evidence
- **TDD Commit Discipline**: RED commit adds Gherkin feature (`opf/opf_payment_initiation_consent_binding_followup_4.feature`), Cucumber runner (`Opf136PaymentConsentAuditCucumberRunnerTest`), scenario driver (`Opf136PaymentConsentAuditScenarioDriver`), unit/concurrency audit chain tests (`PaymentConsentBindingAuditTrailTest`), and WebMvc security tests (`PaymentConsentBindingAuditControllerTest`) prior to GREEN implementation.
- **Party Data Service Suite**: `222` tests passed (`0` failures, `0` errors, `0` skipped); cumulative `MVP-3.manifest` (`junit=76`, `node=11`) and `@mvp|@mvp2|@mvp3` journeys green.
- **JaCoCo Coverage (`identity-access/party-data-service`)**:
  - Bundle: `LINE=91.70%` (`4341/4734`), `INSTRUCTION=91.04%` (`21885/24038`) — exceeds `>= 85%` global and `>= 86%` module gates.
  - Per-class OPF-136 slice: `100.00%` LINE & INSTRUCTION on `PaymentConsentBindingAuditRecord`, `PaymentInitiationReceipt`, `PaymentConsentBindingException`, `PaymentInitiationBindingRequest`, `PaymentInitiationConsentBindingService`, `InMemoryPaymentConsentBindingAuditAdapter`, and `InMemoryPaymentInitiationBindingAdapter`; `94.12%` LINE (`96.58%` INSTRUCTION) on `PaymentInitiationBindingController`.
- **Cross-Module & Policy Gates**:
  - `ai-patterns`: `LINE=91.37%`, `INSTRUCTION=92.11%`
  - `cognitive-layer`: `LINE=93.80%`, `INSTRUCTION=94.74%`
  - `anti-corruption-layer`: `LINE=93.86%`, `INSTRUCTION=94.88%`
  - `opf-nebras-java-sdk`: `LINE=93.10%`, `INSTRUCTION=86.89%`
  - Python CI validators: `61/61` unit tests green, all 17 scripts `>= 88.64%` line coverage; hexagonal domain purity, OpenAPI 3.1, Kong routes, K8s resilience, SB 4.2 adoption, CI hardening, threat model, CAB/ARB pack, and markdown local links all PASS.
