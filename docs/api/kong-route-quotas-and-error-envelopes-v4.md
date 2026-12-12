# OPF-10 (OPF4-T05): Kong Route Splitting, TPP Quotas/Replay Guards, Developer Catalogue & Standardized Errors

## Changes
- `infrastructure/sandbox/kong/kong.yml`:
  - Splits `/internal/keycloak/provision` into `internal-keycloak-provision-route` (`internal-operator-consumers` / `agent-fte-consumers` ACL).
  - Enforces HTTPS (`426`), `owner:` / `audience:` / `replay-protection:` governance tags, credential-scoped `rate-limiting` quotas, `correlation-id` (`X-FAPI-Interaction-ID`), and `request-size-limiting` across all Kong routes.
- `scripts/validate_kong_routes.py` & `scripts/test_validate_kong_routes.py`:
  - CI validator verifying Kong 3.0 routes, mTLS, ACL non-wildcard allowlists, quotas, and FAPI correlation/replay headers under `check_python_coverage.py --min-pct 85`.
- `DeveloperPortalSandboxController` & `OpfErrorEnvelope`:
  - Adds `/portal/sandbox/catalogue` publishing API product metadata, audiences, quotas, onboarding states, and RFC 8594 deprecation policy.
  - Standardizes RFC 9457 `ProblemDetail` / `OpfErrorEnvelope` error taxonomy (`errorCode`, `correlationId`, `timestamp`) with stack-trace/secret redaction (`sanitizeUnexpected`).
