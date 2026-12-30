# OPF-86: Open Finance Consent Scope Validation & Fail-Closed Token Enforcement (`UC-OPF-03`)

- **Card**: `OPF-86` (`UC-OPF-03` / `OPF-FS-03` / `OPF-F11`)
- **Choreography Reference**: [`docs/system_architecture_v4.md`](../system_architecture_v4.md)
- **Gherkin**: [`opf/opf_consent_scope_enforcement.feature`](../../opf/opf_consent_scope_enforcement.feature)
- **Functional Size (COSMIC / ISO 19761)**: `9 CFP` (`FP1` consent scope authorization check = `5 CFP`, `FP2` out-of-scope rejection and audit = `4 CFP`).

## Implemented Hexagonal Slice (`identity-access/party-data-service`)
- **Domain Model** (zero Spring/Jakarta imports):
  - `ConsentScopeEnforcementDecision` (`GRANTED` / `DENIED` decision record with reason code, consent/requested/granted scopes, clientId, interactionId, timestamp)
  - `ConsentScopeAuditRecord` (immutable compliance audit record persisted for both granted and denied outcomes)
  - `ConsentScopeEnforcementException` (fail-closed exception carrying reason code and `auditId`)
  - `ConsentTokenContext` (verified OAuth2/FAPI2 token claims: client identity, sender-constrained `cnf`/mTLS/DPoP binding, expiry, `consent_id` binding, and scope matching)
- **Ports & Application Service**:
  - `ConsentScopeAuditPort` (outbound port) & `InMemoryConsentScopeAuditAdapter`
  - `EnforceConsentScopeUseCase` (inbound port) & `ConsentScopeEnforcementService` (validates token claims, consent existence/expiry/status, and scope inclusion; writes audit record atomically on both `GRANTED` and `DENIED` paths)
- **Web & Security Adapters**:
  - `ConsentScopeEnforcementController`: `GET /open-banking/v3.1/aisp/consents/{consentId}/accounts/{accountId}/balances` and `POST /open-banking/v3.1/aisp/consents/{consentId}/enforce`, secured by `openFinanceAispManager` in `ApiSecurityConfig`, returning HTTP `403 Forbidden` with `code`, `message`, and `auditId` on any enforcement denial.
- **Spring Boot 4.2.1 Migrator Alignment**:
  - Aligned `spring.properties.migrator.fail: on-error` across the 5 Spring Boot `application.yml` files to match Spring Boot `4.2.1` `PropertiesMigrationListener$Fail` enum binding (`on-error` / `on-warning` / `never`).
