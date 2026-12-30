# OPF-131: Open Finance Payment Initiation Consent Binding & Replay Protection — Idempotency (Follow-Up 2)

- **Card**: `OPF-131` (`UC-OPF-03` / `OPF-FS-03` / `OPF-F11`, TaskId `hy0hirigq8vg333ezduatgoz`, Band `S3`, RoutingTier `T4`)
- **Choreography Reference**: [`docs/system_architecture_v4.md`](../system_architecture_v4.md)
- **Gherkin**: [`opf/opf_payment_initiation_consent_binding_followup_2.feature`](../../opf/opf_payment_initiation_consent_binding_followup_2.feature)
- **Functional Size (COSMIC / ISO 19761)**: `9 CFP` (`FP1` Payment consent binding verification `5 CFP`, `FP2` Consent replay rejection and audit `4 CFP`).

## Implemented Hexagonal Slice (`identity-access/party-data-service`)
- **Pure Java 25 Domain Model** (zero Spring/Jakarta imports):
  - `PaymentInitiationBindingRequest`: canonical SHA-256 `payloadFingerprint()` normalizing decimal scale (`stripTrailingZeros()`) and ISO currency case for deterministic idempotency comparison.
  - `PaymentInitiationReceipt`: immutable receipt bound atomically to a single-use payment consent, carrying `idempotentReplay` state and `asIdempotentReplay(auditId)` replay projection preserving the original `paymentId` and `initiatedAt`.
  - `PaymentConsentBindingAuditRecord`: immutable compliance audit trail recording `GRANTED`, `IDEMPOTENT_REPLAY`, and `DENIED` outcomes with reason code, payload fingerprint, and interaction correlation.
  - `PaymentConsentBindingException`: fail-closed domain exception distinguishing HTTP `409 Conflict` (`IDEMPOTENCY_PAYLOAD_CONFLICT`) from HTTP `403 Forbidden` (consent replay, token binding mismatch, expiry, revocation, insufficient scope).
- **Atomic Outbound Ports & Single-Domain Application Service**:
  - `PaymentInitiationBindingPort` / `InMemoryPaymentInitiationBindingAdapter`: atomic synchronized transition across `(clientId, idempotencyKey)` (client-isolated idempotency index preventing cross-TPP receipt harvesting) and `consentId` (single-use consumption lock).
  - `PaymentConsentBindingAuditPort` / `InMemoryPaymentConsentBindingAuditAdapter`: append-only compliance audit adapter indexed by `consentId` and `idempotencyKey`.
  - `BindPaymentInitiationConsentUseCase` / `PaymentInitiationConsentBindingService`: validates required headers/payload, OAuth2 token `consent_id` binding, consent status/expiry/payments scope, and atomically resolves `BOUND`, `IDEMPOTENT_REPLAY_MATCH`, `IDEMPOTENCY_PAYLOAD_CONFLICT`, or `CONSENT_ALREADY_CONSUMED`.
- **Web & Security Adapters**:
  - `PaymentInitiationBindingController`: `POST /open-banking/v3.1/pisp/consents/{consentId}/payments` secured via `openFinanceVrpManager` in `ApiSecurityConfig`, returning `201 Created` (`X-Idempotent-Replay: false`) on initial binding, `200 OK` (`X-Idempotent-Replay: true`) with the original `paymentId` on safe idempotent retry, `409 Conflict` on payload conflict for an existing key, and `403 Forbidden` with `code`, `message`, and `auditId` on any consent replay or mismatch.
- **CI, SB 4.2 Feature Adoption & Trivy CVE Alignment**:
  - Visibility-based free CI runner expression, file-asserting `SpringBoot42FeatureAdoptionStepDefinitions`, anchored SB 4.2 validator checks (`>= 95%` Python coverage), and patched transitive Maven CVE pins (`lz4-java 1.17.1`, `guava 33.8.0-jre`, `snappy-java 1.1.10.13`).
- **OPF-132 Rework Hardening**:
  - Verified `100.00%` LINE coverage across all new domain, service, and persistence classes (`PaymentInitiationBindingRequest`, `PaymentInitiationConsentBindingService`, `PaymentInitiationReceipt`, `PaymentConsentBindingAuditRecord`, `PaymentConsentBindingException`, `InMemoryPaymentInitiationBindingAdapter`, `InMemoryPaymentConsentBindingAuditAdapter`) and `>= 94%` on `PaymentInitiationBindingController`, with full & cumulative `MVP-3.manifest` (`0` skips) and `gitleaks` clean.
