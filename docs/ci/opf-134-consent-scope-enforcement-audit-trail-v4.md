# OPF-134: Open Finance Consent Scope Validation & Fail-Closed Token Enforcement — Audit Trail (Follow-Up 3)

- **Card**: `OPF-134` (`UC-OPF-03` / `OPF-FS-03` / `OPF-F11`, TaskId `trqgwzam5mmwjcc0tg4ctje6`, Band `S3`, RoutingTier `T4`)
- **Choreography Reference**: [`docs/system_architecture_v4.md`](../system_architecture_v4.md)
- **Gherkin**: [`opf/opf_consent_scope_enforcement_followup_3.feature`](../../opf/opf_consent_scope_enforcement_followup_3.feature)
- **Functional Size (COSMIC / ISO 19761)**: `9 CFP` (`FP1` Consent scope authorization check `5 CFP`, `FP2` Out-of-scope rejection and audit `4 CFP`).

## Implemented Hexagonal Slice (`identity-access/party-data-service`)
- **Pure Java 25 Domain Model** (zero Spring/Jakarta imports):
  - `ConsentTokenContext`: immutable verified OAuth2/FAPI2 token context enforcing sender-constrained binding (`cnf`/mTLS/DPoP), expiry, `consent_id` binding, and case-insensitive scope matching.
  - `ConsentScopeEnforcementDecision`: immutable `GRANTED`/`DENIED` decision record with reason code, requested/granted scopes, client identity, and FAPI interaction ID.
  - `ConsentScopeAuditEntry`: immutable **SHA-256 hash-chained compliance audit entry** carrying monotonic sequence number, `previousHash` pointer (rooted at 64-zero `GENESIS_HASH`), `entryHash`, and cryptographic `verifyIntegrity(expectedPreviousHash)` check.
  - `ConsentScopeEnforcementException`: fail-closed exception carrying `reasonCode`, `auditId`, and tamper-evident `entryHash`.
- **Append-Only Outbound Port & Single-Domain Application Service**:
  - `ConsentScopeAuditPort` / `InMemoryConsentScopeAuditAdapter`: synchronized append-only hash-chained log supporting per-consent queries (`findByConsentId`), full audit snapshots (`findAll`), and end-to-end chain verification (`verifyChainIntegrity`).
  - `EnforceConsentScopeUseCase` / `ConsentScopeEnforcementService`: validates authentication, sender-constrained client binding, token expiry, consent binding, consent lifecycle state (expiry/revocation/authorisation), consent scope inclusion, and token scope inclusion; atomically appends hash-chained audit entries on every `GRANTED` and `DENIED` transition.
- **Web & Security Adapters**:
  - `ConsentScopeEnforcementController`: `GET /open-banking/v3.1/aisp/consents/{consentId}/accounts/{accountId}/balances`, `POST /open-banking/v3.1/aisp/consents/{consentId}/enforce`, and `GET /open-banking/v3.1/aisp/consents/{consentId}/audit-trail`, secured by `openFinanceAispManager` in `ApiSecurityConfig`, returning `X-Audit-Chain-Hash` on granted responses and HTTP `403 Forbidden` with `code`, `message`, `auditId`, and `auditHash` on any enforcement denial.
