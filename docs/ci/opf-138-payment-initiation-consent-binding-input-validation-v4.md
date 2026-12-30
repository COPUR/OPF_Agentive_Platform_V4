# OPF-138: Open Finance Payment Initiation Consent Binding & Replay Protection — Input Validation (Follow-Up 6)

- **Card**: `OPF-138` (`UC-OPF-03` / `OPF-FS-03` / `OPF-F11`, TaskId `klv8y4syck78sib1zmy253cz`, Band `S3`, RoutingTier `T4`)
- **Choreography Reference**: [`docs/system_architecture_v4.md`](../system_architecture_v4.md)
- **Gherkin**: [`opf/opf_payment_initiation_consent_binding_followup_6.feature`](../../opf/opf_payment_initiation_consent_binding_followup_6.feature)
- **Debt Cleared**: `DEBT-OPF-5F0F89BC` (`gate_b:ci_failed`), `DEBT-OPF-11DDF676` (`gate_b:independent_audit_missing`), `DEBT-OPF-138A90D5` (`gate_b:coverage_below_85`).

## Implemented Hexagonal Slice (`identity-access/party-data-service`)
- **Pure Java 25 Domain Input Validation** (zero Spring/Jakarta imports):
  - `PaymentInitiationInputValidator`: enforces fail-closed domain validation for Open Finance payment initiation consent binding requests:
    - Safe bounded identifier grammar (`^[A-Za-z0-9._:-]{1,128}$`) for `consentId` (`INVALID_CONSENT_ID`), `Idempotency-Key` (`INVALID_IDEMPOTENCY_KEY`), and `X-FAPI-Interaction-ID` (`INVALID_INTERACTION_ID`) to prevent CRLF/header injection, path traversal, and unbounded key abuse.
    - ISO 13616 IBAN format enforcement (`^[A-Z]{2}[0-9]{2}[A-Z0-9]{11,30}$`) for `creditorAccount` (`INVALID_CREDITOR_ACCOUNT`), with canonical uppercase normalization on receipts and payload fingerprints.
    - ISO 4217 currency code validation (`^[A-Z]{3}$` + `java.util.Currency` verification, `INVALID_CURRENCY_CODE`).
    - Currency-aware minor-unit decimal scale enforcement (`INVALID_AMOUNT_SCALE`, e.g., max 2 decimals for `AED`/`USD`, 0 for `JPY`, 3 for `BHD`).
    - Configurable single-payment amount ceiling (`AMOUNT_EXCEEDS_LIMIT`), externalized via Twelve-Factor property `opf.pisp.max-single-amount` (`${OPF_PISP_MAX_SINGLE_AMOUNT:10000000.00}`).
  - `PaymentInitiationBindingRequest`: canonical uppercase `creditorAccount` normalization in SHA-256 `payloadFingerprint()` so logically identical idempotent retries hash deterministically.
  - `PaymentConsentBindingException`: adds `isBadRequest()` flag preserving backwards compatibility for `409 Conflict` and `403 Forbidden` while mapping domain input validation rejections to HTTP `400 Bad Request`.
- **Single-Domain Application Service & Web Adapter**:
  - `PaymentInitiationConsentBindingService`: runs `PaymentInitiationInputValidator` prior to consent lookup and atomic binding; records an immutable `DENIED` `PaymentConsentBindingAuditRecord` for every rejected input and leaves consent/binding state untouched (zero state corruption).
  - `PaymentInitiationBindingController`: maps `badRequest` domain exceptions and `HttpMessageNotReadableException` (`MALFORMED_PAYMENT_PAYLOAD`) to HTTP `400 Bad Request` with structured `{code, message, auditId}` responses.
- **Verification**:
  - Gherkin-first RED-before-GREEN commit history (`Opf138PaymentInputValidationCucumberRunnerTest`, `PaymentInitiationConsentBindingServiceInputValidationTest`, `PaymentInitiationBindingControllerInputValidationTest`, `PaymentInitiationInputValidatorTest`).
  - Zero tests deleted, skipped, or weakened; full multi-module Maven reactor `mvn verify` with JaCoCo `>= 85%` bundle and per-module coverage and `100%` coverage on new OPF-138 domain/service classes.
