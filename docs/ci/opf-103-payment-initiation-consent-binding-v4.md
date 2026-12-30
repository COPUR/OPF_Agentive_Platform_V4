# OPF-103: Open Finance Payment Initiation Consent Binding & Replay Protection (`UC-OPF-03`)

- **Card**: `OPF-103` (`UC-OPF-03` / `OPF-FS-03` / `OPF-F11`, TaskId `gotyvmoni08mxrqcbgw1ozxj`, Band `S3`, RoutingTier `T4`)
- **Choreography Reference**: [`docs/system_architecture_v4.md`](../system_architecture_v4.md)
- **Gherkin**: [`opf/opf_payment_initiation_consent_binding.feature`](../../opf/opf_payment_initiation_consent_binding.feature)
- **Functional Size (COSMIC / ISO 19761)**: `9 CFP` (`FP1` Payment consent binding verification `5 CFP`, `FP2` Consent replay rejection and audit `4 CFP`).

## Implemented Hexagonal Slice (`identity-access/party-data-service`)
- **Domain Model** (100% pure Java 25, zero framework imports):
  - `PaymentInitiationBindingRequest` (SHA-256 `payloadFingerprint()` over `consentId|creditorAccount|amount|currency`)
  - `PaymentInitiationReceipt` (immutable idempotent receipt bound atomically to a single-use consent)
  - `PaymentConsentBindingAuditRecord` (`GRANTED`, `IDEMPOTENT_REPLAY`, `DENIED` compliance audit trail)
  - `PaymentConsentBindingException` (fail-closed exception carrying `reasonCode` & `auditId`)
- **Ports & Application Service**:
  - `PaymentInitiationBindingPort` / `InMemoryPaymentInitiationBindingAdapter` (lock-free atomic single-use consent binding via `ConcurrentHashMap.putIfAbsent` + idempotency registry)
  - `PaymentConsentBindingAuditPort` / `InMemoryPaymentConsentBindingAuditAdapter`
  - `BindPaymentInitiationConsentUseCase` / `PaymentInitiationConsentBindingService`
- **Web & Security Adapters**:
  - `PaymentInitiationBindingController`: `POST /open-banking/v3.1/pisp/consents/{consentId}/payments`, secured via `openFinanceVrpManager` in `ApiSecurityConfig`, returning `201 Created` on atomic binding / idempotent replay and `403 Forbidden` with `code`, `message`, and `auditId` on any replay or mismatch.
- **Spring Boot 4.2.1 Migrator & BDD Baseline Alignment**:
  - Aligned `spring.properties.migrator.fail: on-error` across all 5 Spring Boot `application.yml` files (`PropertiesMigrationListener$Fail` on Boot `4.2.1`) and added `When` steps to `opf/24_spring_boot_4_2_feature_adoption.feature` so `OpfGherkinAcceptanceLockedTest` passes `5/5`.
