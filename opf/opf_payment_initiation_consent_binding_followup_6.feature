@OPF-138 @UC-OPF-03 @OPF-FS-03 @OPF-F11 @ba-mvp @mvp3
Feature: Open Finance payment initiation consent binding and replay protection: input validation (follow-up 6)
  As the owner operating the OPF delivery stream
  I want Open Finance payment initiation consent binding and replay protection: input validation (follow-up 6)
  So that Open Finance agentive platform consent, account, and payment journeys

  @p0 @happy
  Scenario: Well-formed payment initiation inputs pass domain validation and bind single-use consent atomically
    Given the OPF service domain follows choreography reference "docs/system_architecture_v4.md"
    When a valid domain request for "OPF-138" is processed
    Then the operation completes atomically and records an auditable outcome

  @p0 @negative
  Scenario: Malformed payment initiation input is rejected fail-closed with HTTP 400 validation error and zero state corruption
    Given a malformed or out-of-policy request for "OPF-138"
    When the OPF domain validates the request
    Then it fails closed with an explicit error and zero state corruption
