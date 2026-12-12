# OPF-9 (OPF4-T04): Keycloak Admin API Integration & CI OpenAPI Validation

## Changes
- `identity-access/party-data-service/src/main/java/com/xbank/opf/party/infrastructure/adapter/out/idp/KeycloakClientProvisioningAdapter.java`:
  - Supports `opf.keycloak.admin-token-file` mounted secret resolution when `admin-token` is unset (`resolveAdminToken`).
  - Reconciles HTTP `409 Conflict` idempotently during client provisioning and fails closed with explicit `IllegalStateException` messages on Admin API 4xx/5xx or communication errors.
- `identity-access/party-data-service/src/test/java/com/xbank/opf/party/infrastructure/adapter/out/idp/KeycloakAdminApiIntegrationTest.java`:
  - Exercises real loopback HTTP provisioning over `com.sun.net.httpserver.HttpServer`, mounted bearer secret reading, idempotent `409` retry recovery, and fail-closed `401` handling.
- `scripts/validate_openapi.py` & `scripts/test_validate_openapi.py`:
  - Validates OpenAPI `3.1.x` metadata, core API paths, `operationId`/`responses`/`security` declarations, and `$ref` resolution across components in `.github/workflows/opf-devsecops-v4.yml` (enforced with >= 85% coverage in `check_python_coverage.py`).
