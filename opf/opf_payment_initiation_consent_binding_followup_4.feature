@OPF-136 @UC-OPF-03 @OPF-FS-03 @OPF-F11 @ba-mvp @mvp3
Feature: Open Finance payment initiation consent binding and replay protection: audit trail (follow-up 4)
  As the owner operating the OPF delivery stream
  I want Open Finance payment initiation consent binding and replay protection: audit trail (follow-up 4)
  So that Open Finance agentive platform consent, account, and payment journeys

  @p0 @happy
  Scenario: The service provides auditable state transitions for Open Finance payment initiation consent binding and replay protection
    Given the OPF service domain follows choreography reference "docs/system_architecture_v4.md"
    When a valid domain request for "OPF-136" is processed
    Then the operation completes atomically and records an auditable outcome

  @p0 @negative
  Scenario: Replayed or mismatched payment initiation consent is rejected fail-closed with HTTP 403 and audit trail
    Given a malformed or out-of-policy request for "OPF-136"
    When the OPF domain validates the request
    Then it fails closed with an explicit error and zero state corruption
