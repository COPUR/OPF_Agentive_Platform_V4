@OPF-148 @UC-OPF-03 @OPF-FS-03 @OPF-F11 @ba-mvp @mvp3
Feature: Open Finance payment initiation consent binding and replay protection: observability (follow-up 12)
  As the owner operating the OPF delivery stream
  I want observable failures, W3C traceparent correlation, classified telemetry, and bounded operational diagnostics for Open Finance payment initiation consent binding and replay protection
  So that Open Finance agentive platform consent, account, and payment journeys surface actionable failure evidence without leaking credentials, IBANs, or violating I/O budgets

  @p0 @happy
  Scenario: The service provides observable failures and operational diagnostics for Open Finance payment initiation consent binding and replay protection
    Given the OPF service domain follows choreography reference "docs/system_architecture_v4.md"
    When a valid domain request for "OPF-148" is processed
    Then the operation completes atomically and records an auditable outcome

  @p0 @negative
  Scenario: Replayed or mismatched payment initiation consent is rejected fail-closed with HTTP 403 and audit trail
    Given a malformed or out-of-policy request for "OPF-148"
    When the OPF domain validates the request
    Then it fails closed with an explicit error and zero state corruption

  @observability @telemetry
  Scenario: Bound, idempotently replayed, and rejected payment initiations emit classified telemetry, W3C traceparent correlation, and redacted sensitive headers
    Given an observable Open Finance payment binding service with alert denial threshold 0.50 and max recent failures 10
    When a payment consent is bound, idempotently replayed with traceparent "00-7cf92f3577b34da6a3ce929d0e0e4799-00f067aa0ba902c8-01", and replayed with a new key using a sensitive client header
    Then the payment diagnostics snapshot reports status "HEALTHY" with 1 granted, 1 idempotent replay, 1 denied, 1 replay violation, traceId "7cf92f3577b34da6a3ce929d0e0e4799", and redacted sensitive client values

  @observability @failure-diagnostics
  Scenario: Single-use consent replay, payload conflict, token mismatch, and expired consent classify observable failures and degrade operational health above alert threshold
    Given an observable Open Finance payment binding service with alert denial threshold 0.50 and max recent failures 10
    When a payment consent binding succeeds followed by payload conflict, single-use consent replay, token mismatch, and expired consent denials across 5 requests
    Then payment diagnostics report status "DEGRADED" with classified failure categories "IDEMPOTENCY_CONFLICT", "REPLAY_VIOLATION", "AUTH_FAILURE", and "CONSENT_STATE_FAILURE" and verified SHA-256 audit integrity

  @observability @sink-isolation
  Scenario: Telemetry sink failure never bypasses fail-closed payment consent binding or replay protection and surfaces degraded operational health
    Given an observable Open Finance payment binding service whose telemetry sink fails on record
    When a valid payment consent is bound and then replayed with a different idempotency key
    Then the initial payment binds atomically, the replay still fails closed with "CONSENT_ALREADY_CONSUMED", and payment diagnostics report status "DEGRADED" with 2 sink failures

  @observability @io-budget
  Scenario: Observable payment initiation consent binding satisfies bounded ring-buffer memory, repository IO budget, zero filesystem scans, and latency gates
    Given an observable Open Finance payment binding service with alert denial threshold 0.90 and max recent failures 10
    When 30 idempotent payment initiations and 25 single-use replay rejections execute under the bounded repository IO probe
    Then payment recent failure diagnostics remain capped at 10 entries, repository reads stay at most 1 per request with zero filesystem scans, and burst completes within 500 ms
