@OPF-147 @UC-OPF-03 @OPF-FS-03 @OPF-F11 @ba-mvp @mvp3
Feature: Open Finance consent scope validation and fail-closed token enforcement: observability (follow-up 11)
  As the owner operating the OPF delivery stream
  I want observable failures, W3C traceparent correlation, classified telemetry, and bounded operational diagnostics for Open Finance consent scope enforcement
  So that Open Finance agentive platform consent, account, and payment journeys surface actionable failure evidence without leaking credentials or violating I/O budgets

  @p0 @happy
  Scenario: The service provides observable failures and operational diagnostics for Open Finance consent scope validation and fail-closed token enforcement
    Given the OPF service domain follows choreography reference "docs/system_architecture_v4.md"
    When a valid domain request for "OPF-147" is processed
    Then the operation completes atomically and records an auditable outcome

  @p0 @negative
  Scenario: Request exceeding granted consent scope or expired consent is rejected with HTTP 403 and audited
    Given a malformed or out-of-policy request for "OPF-147"
    When the OPF domain validates the request
    Then it fails closed with an explicit error and zero state corruption

  @observability @telemetry
  Scenario: Authorised and denied consent scope checks emit classified telemetry, W3C traceparent correlation, and redacted failure diagnostics
    Given an observable Open Finance consent service with alert denial threshold 0.50 and max recent failures 10
    When an authorised balance scope check succeeds with traceparent "00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01" and a payments overreach fails with sensitive client header
    Then the operational diagnostics snapshot reports status "HEALTHY" with 1 granted, 1 denied, traceId "4bf92f3577b34da6a3ce929d0e0e4736", and redacted sensitive client values

  @observability @failure-diagnostics
  Scenario: Scope overreach, expired consent, and stale version conflicts classify observable failures and degrade operational health above alert threshold
    Given an observable Open Finance consent service with alert denial threshold 0.50 and max recent failures 10
    When scope overreach, expired consent, and stale version conflict denials occur across 4 enforcement requests
    Then diagnostics report status "DEGRADED" with classified failure categories "SCOPE_VIOLATION", "CONSENT_STATE_FAILURE", and "CONCURRENCY_CONFLICT" and verified SHA-256 audit integrity

  @observability @sink-isolation
  Scenario: Telemetry sink failure never bypasses fail-closed consent enforcement and surfaces degraded operational health
    Given an observable Open Finance consent service whose telemetry sink fails on record
    When an out-of-scope request and a valid balance request are evaluated
    Then the out-of-scope request still fails closed with "CONSENT_SCOPE_INSUFFICIENT", the valid request succeeds, and diagnostics report status "DEGRADED" with 2 sink failures

  @observability @io-budget
  Scenario: Observable consent scope enforcement satisfies bounded ring-buffer memory, repository IO budget, zero filesystem scans, and latency gates
    Given an observable Open Finance consent service with alert denial threshold 0.90 and max recent failures 10
    When 40 consent scope enforcements and 25 scope denials execute under the bounded repository IO probe
    Then recent failure diagnostics remain capped at 10 entries, repository reads stay at most 1 per request with zero filesystem scans, and burst completes within 500 ms
