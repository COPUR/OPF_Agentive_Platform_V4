@OPF-130 @UC-OPF-03 @OPF-FS-03 @OPF-F11 @ba-mvp @mvp3
Feature: Open Finance consent scope validation and fail-closed token enforcement: idempotency (follow-up 1)
  As the owner operating the OPF delivery stream
  I want Open Finance consent scope validation and fail-closed token enforcement: idempotency (follow-up 1)
  So that Open Finance agentive platform consent, account, and payment journeys

  @p0 @happy
  Scenario: The service provides idempotent handling of repeated requests for Open Finance consent scope validation and fail-closed token enforcement
    Given the OPF service domain follows choreography reference "docs/system_architecture_v4.md"
    When a valid domain request for "OPF-130" is processed
    Then the operation completes atomically and records an auditable outcome

  @p0 @negative
  Scenario: Request exceeding granted consent scope or expired consent is rejected with HTTP 403 and audited
    Given a malformed or out-of-policy request for "OPF-130"
    When the OPF domain validates the request
    Then it fails closed with an explicit error and zero state corruption
