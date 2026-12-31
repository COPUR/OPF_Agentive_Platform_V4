@OPF-72 @UC-OPF-BACKLOG @OPF-FS-BACKLOG @OPF-F-72 @kaneo-backlog @mvp3
Feature: [UAE-OF] Ozone Connect health check and connectivity endpoints
  As an LFI exposing Ozone Connect v2.1 connectivity endpoints to the API Hub
  I want GET /hello, GET /hello-mtls, and GET /echo-cert endpoints enforced over mTLS and RBAC
  So that the API Hub verifies connectivity and client certificates within the response-time policy without exposing secrets

  @happy
  Scenario: API Hub calls GET /hello, GET /hello-mtls, and GET /echo-cert over valid mTLS within response-time policy without exposing secrets
    Given an Ozone Connect v2.1 LFI connectivity service with response-time policy 250 ms and a valid mTLS client certificate
    When the API Hub calls "GET /hello", "GET /hello-mtls", and "GET /echo-cert" over mTLS
    Then all three endpoints answer within the response-time policy and echo sanitized certificate metadata with zero secrets exposed

  @negative
  Scenario: A client without a valid mTLS certificate is refused fail-closed on GET /hello-mtls and GET /echo-cert
    Given an Ozone Connect v2.1 LFI connectivity service with response-time policy 250 ms and a missing or invalid client certificate
    When the client calls "GET /hello-mtls" and "GET /echo-cert" without a valid certificate
    Then both calls are refused fail-closed with explicit error code "MTLS_CERT_MISSING" and zero partial state is written

  @idempotency
  Scenario: Repeated calls to GET /hello, GET /hello-mtls, and GET /echo-cert return deterministic responses with zero side effects
    Given an Ozone Connect v2.1 LFI connectivity service with response-time policy 250 ms and a valid mTLS client certificate
    When the API Hub repeats "GET /hello", "GET /hello-mtls", and "GET /echo-cert" twice with the same client certificate
    Then both responses are identical across all three endpoints with zero duplicate state created
