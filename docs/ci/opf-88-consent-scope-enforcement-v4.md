# OPF-88: Open Finance Consent Scope Validation & Fail-Closed Token Enforcement (`UC-OPF-03`)

- **Card**: `OPF-88` (`UC-OPF-03` / `OPF-FS-03` / `OPF-F11`, TaskId `n3en4jv6z06eqwe2ilhnz5yn`, Band `S3`, RoutingTier `T4`)
- **Choreography Reference**: [`docs/system_architecture_v4.md`](../system_architecture_v4.md)
- **Gherkin**: [`opf/opf_consent_scope_enforcement.feature`](../../opf/opf_consent_scope_enforcement.feature)
- **Functional Size (COSMIC / ISO 19761)**: `9 CFP` (`FP1` consent scope authorization check = `5 CFP`, `FP2` out-of-scope rejection and audit = `4 CFP`).

## Implemented Hexagonal Slice (`identity-access/party-data-service`)
- **Domain Model** (100% pure Java 25, zero framework imports):
  - `ConsentScopeEnforcementDecision`, `ConsentScopeAuditRecord`, `ConsentScopeEnforcementException`, `ConsentTokenContext`
- **Ports & Application Service**:
  - `ConsentScopeAuditPort` / `InMemoryConsentScopeAuditAdapter`
  - `EnforceConsentScopeUseCase` / `ConsentScopeEnforcementService` (validates client identity, sender-constrained mTLS/DPoP binding, token expiry, `consent_id` binding, token scopes, consent validity window & status, and consent scope inclusion; records immutable `GRANTED` and `DENIED` audit records atomically)
- **Web & Security Adapters**:
  - `ConsentScopeEnforcementController` (`GET /open-banking/v3.1/aisp/consents/{consentId}/accounts/{accountId}/balances` & `POST /open-banking/v3.1/aisp/consents/{consentId}/enforce`), secured via `openFinanceAispManager` in `ApiSecurityConfig`, returning HTTP `403 Forbidden` with `code`, `message`, and `auditId` on any denial.
- **Spring Boot 4.2.1 Migrator & BDD Baseline Alignment**:
  - Aligned `spring.properties.migrator.fail: on-error` across all 5 Spring Boot `application.yml` files (`PropertiesMigrationListener$Fail` on Boot `4.2.1`) and added `When` steps to `opf/24_spring_boot_4_2_feature_adoption.feature` so `OpfGherkinAcceptanceLockedTest` passes `5/5`.
