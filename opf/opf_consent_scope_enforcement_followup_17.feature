@OPF-154 @UC-OPF-03 @OPF-FS-03 @OPF-F11 @ba-mvp @mvp3
Feature: Open Finance consent scope validation and fail-closed token enforcement: input validation (follow-up 17)
  As the owner operating the OPF delivery stream
  I want bounded, deterministic, fail-closed input validation for consent identifiers, account identifiers, OAuth scope payloads, FAPI interaction headers, CAS versions, W3C traceparent headers, and preflight validation with Layer 1 I/O budget gates
  So that Open Finance agentive platform consent, account, and payment journeys reject malformed or out-of-policy inputs before any repository I/O with auditable outcomes and zero state corruption

  @p0 @happy
  Scenario: The service provides validation of malformed input for Open Finance consent scope validation and fail-closed token enforcement
    Given the OPF service domain follows choreography reference "docs/system_architecture_v4.md"
    When a valid domain request for "OPF-154" is processed
    Then the operation completes atomically and records an auditable outcome

  @p0 @negative
  Scenario: Request exceeding granted consent scope or expired consent is rejected with HTTP 403 and audited
    Given a malformed or out-of-policy request for "OPF-154"
    When the OPF domain validates the request
    Then it fails closed with an explicit error and zero state corruption

  @validation @identifiers-headers
  Scenario: Malformed consent IDs, account IDs, CRLF-injected interaction headers, and secret-bearing correlation headers fail closed before any repository read
    Given an input-validated Open Finance consent service with max identifier length 64 and max scope tokens 4
    When requests with path-traversal consent ID, injection account ID, CRLF interaction header, and bearer-leaking interaction header are submitted
    Then each malformed input fails closed with explicit validation codes, zero repository reads, zero balance fetches, and verified SHA-256 audit integrity

  @validation @scopes-versions
  Scenario: Oversized, duplicate, empty-delimited, or control-character scope strings and negative expected versions fail closed while valid comma-delimited scopes normalize cleanly
    Given an input-validated Open Finance consent service with max identifier length 64 and max scope tokens 4
    When oversized scopes, duplicate scopes, empty comma delimiters, negative expected versions, and valid comma-delimited scopes are evaluated
    Then every malformed scope or negative version fails closed with zero repository reads while the valid comma-delimited scope normalizes and grants access

  @validation @preflight-killswitch
  Scenario: Preflight input validation aggregates all field violations with zero state mutation and respects the Layer 3 kill switch without weakening core enforcement
    Given an input-validated Open Finance consent service with strict traceparent validation enabled
    When a multi-defect preflight payload is evaluated and then the input validation kill switch is turned off
    Then preflight reports all field violations atomically with zero repository reads, and disabling the kill switch returns 503 on preflight while core consent scope enforcement stays fail-closed

  @validation @io-budget
  Scenario: Input validation satisfies Layer 1 zero-I/O rejection budget, bounded latency, and zero filesystem scans on request paths
    Given an input-validated Open Finance consent service with max identifier length 64 and max scope tokens 4
    When 128 malformed inputs and 64 valid scope enforcement requests execute under the bounded repository IO probe
    Then malformed inputs trigger 0 repository reads, total repository reads stay at most 64 with zero filesystem scans, and burst completes within 500 ms
