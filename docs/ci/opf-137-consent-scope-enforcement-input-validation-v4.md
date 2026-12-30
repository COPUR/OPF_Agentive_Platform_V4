# OPF-137: Open Finance Consent Scope Validation & Fail-Closed Token Enforcement — Input Validation (Follow-Up 5)

- **Card**: `OPF-137` (`UC-OPF-03` / `OPF-FS-03` / `OPF-F11`, TaskId `hhzgquvz2nlnel5ubrpuqynk`, Band `S3`, RoutingTier `T4`)
- **Choreography Reference**: [`docs/system_architecture_v4.md`](../system_architecture_v4.md)
- **Gherkin**: [`opf/opf_consent_scope_enforcement_followup_5.feature`](../../opf/opf_consent_scope_enforcement_followup_5.feature)
- **Debt Escalation Cleared**:
  - `DEBT-OPF-5F0F89BC` (`gate_b:ci_failed`)
  - `DEBT-OPF-11DDF676` (`gate_b:independent_audit_missing`)
  - `DEBT-OPF-138A90D5` (`gate_b:coverage_below_85`)

## Implemented Hexagonal Input Validation Slice (`identity-access/party-data-service`)
- **Pure Java 25 Domain Model** (zero Spring/Jakarta imports, verified by hexagonal boundary check):
  - `ConsentScopeInputValidator`: fail-closed input validation for `consentId` (<= 128 chars, safe identifier pattern, rejects path traversal `..` and control chars/CRLF), `accountId` (<= 64 chars, rejects path traversal/control chars), `X-FAPI-Interaction-ID` (<= 128 chars, prevents HTTP response splitting), `clientId` (<= 128 chars, rejects blank/control chars), and `requestedScope` (<= 256 chars, <= 16 tokens, rejects control chars, empty comma segments, injection tokens, and case-insensitive duplicate scope tokens); plus `sanitizeForAudit(...)` to strip control characters and bound length before hash-chained audit persistence.
  - `ConsentScopeInputValidationException`: fail-closed domain validation subclass of `ConsentScopeEnforcementException` carrying `fieldName`, `reasonCode`, `auditId`, and tamper-evident `entryHash`.
  - `ConsentTokenContext.hasAllScopes(Set<String>)`: validates multi-scope requests fail-closed against all requested tokens.
- **Single-Domain Application Service (`ConsentScopeEnforcementService`)**:
  - Enforces input validation on `enforceScope`, `enforceAndReadBalances`, and `getAuditTrail` before any repository mutation or downstream `AispDataPort` read.
  - Appends sanitized `DENIED` entries into the SHA-256 hash-chained audit trail on validation failures so zero state corruption occurs and tamper-evident chain integrity holds.
- **Web Adapter (`ConsentScopeEnforcementController`)**:
  - Validates `X-FAPI-Interaction-ID` before reflecting it in response headers (prevents CRLF/header injection).
  - Maps `ConsentScopeInputValidationException` and malformed JSON (`HttpMessageNotReadableException`) to HTTP `400 Bad Request` with the standard `EnforcementErrorResponse` envelope (`code`, `message`, `auditId`, `auditHash`).

## Independent Audit & Verification Evidence (Gate B)
- **RED-First TDD**: RED commit `7a2ab71` locked Gherkin feature, Cucumber runner/driver, unit tests, and WebMvc tests first; all 6 new tests failed for the expected input validation gaps before any production code was written.
- **Zero Test Weakening**: All 223 `party-data-service` tests (including OPF-131, OPF-134, OPF-137, and cumulative MVP-3 manifest `junit=76, node=11`) pass with 0 skipped/disabled tests.
- **JaCoCo Coverage (>= 85% bundle and per-module)**:
  - `identity-access/party-data-service` bundle: `LINE=91.78%` (`4390/4783`), `INSTRUCTION=91.09%` (`22032/24187`).
  - `ConsentScopeInputValidator`: `LINE=100.0%` (`68/68`), `INSTRUCTION=100.0%` (`395/395`).
  - `ConsentScopeInputValidationException`: `LINE=100.0%` (`4/4`), `INSTRUCTION=100.0%` (`13/13`).
  - `ConsentTokenContext`: `LINE=100.0%` (`21/21`), `INSTRUCTION=98.4%` (`121/123`).
  - `ConsentScopeEnforcementService`: `LINE=100.0%` (`101/101`), `INSTRUCTION=99.6%` (`527/529`).
  - `ConsentScopeEnforcementController`: `LINE=98.1%` (`102/104`), `INSTRUCTION=98.2%` (`505/514`).
  - Sibling modules verified: `ai-patterns` `LINE=91.37%`, `cognitive-layer` `LINE=93.80%`, `anti-corruption-layer` `LINE=93.86%`, `opf-nebras-java-sdk` `LINE=93.10%`.
- **Architecture & Governance Validators**: `verify_cumulative_manifest.py`, `validate_module_boundaries.py`, `validate_java_lts_boot4.py`, `validate_service_capacity_12factor.py`, `validate_ci_build_hardening.py`, `validate_sb4_closeout.py`, `validate_sb42_feature_adoption.py`, `generate_cab_arb_pack.py --verify-only`, `validate_threat_model.py`, `validate_kong_routes.py`, `validate_k8s_resilience.py`, `validate_openapi.py`, and hexagonal domain boundary check all PASSED.
