@OPF-137 @UC-OPF-03 @OPF-FS-03 @OPF-F11 @ba-mvp @mvp3
Feature: Open Finance consent scope validation and fail-closed token enforcement: input validation (follow-up 5)
  As the owner operating the OPF delivery stream
  I want Open Finance consent scope validation and fail-closed token enforcement: input validation (follow-up 5)
  So that malformed consent identifiers, account identifiers, scope expressions, and FAPI headers are rejected fail-closed with zero state corruption

  @p0 @happy
  Scenario: Validated multi-scope and FAPI-header-compliant Open Finance consent scope enforcement succeeds atomically
    Given the OPF service domain follows choreography reference "docs/system_architecture_v4.md"
    When a valid domain request for "OPF-137" is processed
    Then the operation completes atomically and records an auditable outcome

  @p0 @negative
  Scenario: Malformed consent ID, account ID, scope expression, or FAPI interaction header fails closed with explicit validation error and zero state corruption
    Given a malformed or out-of-policy request for "OPF-137"
    When the OPF domain validates the request
    Then it fails closed with an explicit error and zero state corruption
