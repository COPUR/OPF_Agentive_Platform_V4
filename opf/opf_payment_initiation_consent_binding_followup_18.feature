@OPF-155 @UC-OPF-03 @OPF-FS-03 @OPF-F11 @ba-mvp @mvp3
Feature: Open Finance payment initiation consent binding and replay protection: input validation (follow-up 18)
  As the owner operating the OPF delivery stream
  I want bounded, deterministic, fail-closed input validation for payment consent identifiers, Idempotency-Key headers, ISO 13616 / Mod-97 creditor IBANs, ISO 4217 currencies, payment amount bounds and decimal scale, FAPI interaction headers, W3C traceparent headers, and preflight validation with Layer 1 I/O budget gates
  So that Open Finance agentive platform consent, account, and payment journeys reject malformed or out-of-policy payment requests before any repository I/O with auditable outcomes and zero state corruption

  @p0 @happy
  Scenario: The service provides validation of malformed input for Open Finance payment initiation consent binding and replay protection
    Given the OPF service domain follows choreography reference "docs/system_architecture_v4.md"
    When a valid domain request for "OPF-155" is processed
    Then the operation completes atomically and records an auditable outcome

  @p0 @negative
  Scenario: Replayed or mismatched payment initiation consent is rejected fail-closed with HTTP 403 and audit trail
    Given a malformed or out-of-policy request for "OPF-155"
    When the OPF domain validates the request
    Then it fails closed with an explicit error and zero state corruption

  @validation @iban-amount-currency
  Scenario: Invalid IBAN structure or Mod-97 checksum, unsupported ISO 4217 currencies, excessive decimal scale, and over-limit or scientific-exponent amounts fail closed before any repository read
    Given an input-validated Open Finance payment binding service with max amount 50000.00 and allowed currencies "AED,USD,EUR"
    When payment requests with bad IBAN checksum, unsupported currency, 3-decimal amount, over-limit amount, and huge-exponent amount are submitted
    Then each malformed payment payload fails closed with explicit validation codes, zero repository reads, zero binding writes, and verified SHA-256 audit integrity

  @validation @identifiers-headers
  Scenario: Malformed consent IDs, unsafe Idempotency-Key headers, CRLF interaction headers, and secret-bearing correlation headers fail closed before any repository read
    Given an input-validated Open Finance payment binding service with max amount 50000.00 and allowed currencies "AED,USD,EUR"
    When payment requests with path-traversal consent ID, unsafe Idempotency-Key, CRLF interaction ID, and bearer-leaking interaction ID are submitted
    Then each malformed payment header or identifier fails closed with explicit validation codes, zero repository reads, and verified SHA-256 audit integrity

  @validation @preflight-killswitch
  Scenario: Preflight payment input validation aggregates all field violations with masked IBAN hygiene and respects the Layer 3 kill switch without weakening single-use replay protection
    Given an input-validated Open Finance payment binding service with strict traceparent validation enabled
    When a multi-defect payment preflight request is evaluated and then the input validation kill switch is turned off
    Then payment preflight reports all violations atomically with zero repository reads, and disabling the kill switch returns 503 on preflight while single-use replay protection stays fail-closed

  @validation @io-budget
  Scenario: Payment input validation satisfies Layer 1 zero-I/O rejection budget, bounded latency, and zero filesystem scans on request paths
    Given an input-validated Open Finance payment binding service with max amount 50000.00 and allowed currencies "AED,USD,EUR"
    When 128 malformed payment requests and 64 valid idempotent payment requests execute under the bounded repository IO probe
    Then malformed payment requests trigger 0 repository reads, total repository reads stay at most 64 with zero filesystem scans, and burst completes within 500 ms
