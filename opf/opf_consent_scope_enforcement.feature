@OPF-104 @UC-OPF-03 @OPF-FS-03 @OPF-F11 @ba-mvp @mvp3
Feature: Open Finance consent scope validation and fail-closed token enforcement
  As the owner operating the OPF delivery stream
  I want Open Finance consent scope validation and fail-closed token enforcement
  So that Open Finance agentive platform consent, account, and payment journeys

  @p0 @happy
  Scenario: Authorized TPP reads account balances within granted consent scope and validity window
    Given the OPF service domain follows choreography reference "docs/system_architecture_v4.md"
    When a valid domain request for "OPF-104" is processed
    Then the operation completes atomically and records an auditable outcome

  @p0 @negative
  Scenario: Request exceeding granted consent scope or expired consent is rejected with HTTP 403 and audited
    Given a malformed or out-of-policy request for "OPF-104"
    When the OPF domain validates the request
    Then it fails closed with an explicit error and zero state corruption
