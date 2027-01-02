@OPF-145 @UC-OPF-03 @OPF-FS-03 @OPF-F11 @ba-mvp @mvp3
Feature: Open Finance consent scope validation and fail-closed token enforcement: recovery (follow-up 9)
  As the owner operating the OPF delivery stream
  I want Open Finance consent scope validation and fail-closed token enforcement: recovery (follow-up 9)
  So that Open Finance agentive platform consent, account, and payment journeys recover from transient downstream failures without weakening fail-closed security or corrupting audit state

  @p0 @happy
  Scenario: The service provides recovery from transient downstream failures for Open Finance consent scope validation and fail-closed token enforcement
    Given the OPF service domain follows choreography reference "docs/system_architecture_v4.md"
    When a valid domain request for "OPF-145" is processed
    Then the operation completes atomically and records an auditable outcome

  @p0 @negative
  Scenario: Request exceeding granted consent scope or expired consent is rejected with HTTP 403 and audited
    Given a malformed or out-of-policy request for "OPF-145"
    When the OPF domain validates the request
    Then it fails closed with an explicit error and zero state corruption

  @recovery @transient-retry
  Scenario: Transient consent store and AISP downstream failures recover within bounded retry ceiling with a single unbroken audit record
    Given an authorised Open Finance consent with scopes "accounts balances" under recovery policy maxAttempts 3 threshold 3 openSeconds 30
    When the consent repository fails transiently 2 times and the AISP balance port fails transiently 1 time during balance scope enforcement
    Then the balance scope request recovers with outcome "GRANTED" with 1 unbroken SHA-256 audit entry and closed circuit breakers

  @recovery @circuit-breaker
  Scenario: Persistent downstream outage trips the circuit breaker fail-closed and recovers via a half-open probe after cooldown
    Given an authorised Open Finance consent with scopes "accounts balances" under recovery policy maxAttempts 2 threshold 2 openSeconds 30
    When the consent repository experiences a persistent outage across 2 enforcement attempts
    Then the circuit breaker for "CONSENT_REPOSITORY" opens and fast-fails with reason "CIRCUIT_BREAKER_OPEN" using 0 downstream calls
    When the cooldown clock advances by 31 seconds and the consent repository recovers
    Then the half-open probe succeeds and closes the circuit breaker for "CONSENT_REPOSITORY" with a verified SHA-256 audit chain

  @recovery @audit-fail-closed
  Scenario: Persistent compliance audit persistence failure fails closed without ever returning an unaudited grant
    Given an authorised Open Finance consent with scopes "accounts balances" under recovery policy maxAttempts 2 threshold 2 openSeconds 30
    When the compliance audit port fails transiently on every append attempt
    Then scope enforcement fails closed with reason "AUDIT_PERSISTENCE_UNAVAILABLE" and zero unaudited grants are emitted

  @recovery @io-budget
  Scenario: Recovery enforcement satisfies bounded retry ceiling and IO budget gates with zero filesystem scans
    Given an authorised Open Finance consent with scopes "accounts balances" under recovery policy maxAttempts 3 threshold 3 openSeconds 30
    When 24 balance scope checks execute with intermittent single transient failures under the bounded recovery IO probe
    Then every request stays within 3 downstream attempts with zero filesystem scans and completes within 500 ms
