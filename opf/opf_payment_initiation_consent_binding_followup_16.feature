@OPF-153 @UC-OPF-03 @OPF-FS-03 @OPF-F11 @ba-mvp @mvp3
Feature: Open Finance payment initiation consent binding and replay protection: audit trail (follow-up 16)
  As the owner operating the OPF delivery stream
  I want anchored bounded SHA-256 hash-chained payment audit retention, tamper-pinpointing cryptographic verification reports, bounded cursor-paginated and filtered payment audit queries, and kill-switch-guarded audit read endpoints for Open Finance payment initiation consent binding
  So that Open Finance agentive platform consent, account, and payment journeys maintain verifiable state-transition compliance trails without unbounded memory growth, O(N) scans, or I/O budget violations

  @p0 @happy
  Scenario: The service provides auditable state transitions for Open Finance payment initiation consent binding and replay protection
    Given the OPF service domain follows choreography reference "docs/system_architecture_v4.md"
    When a valid domain request for "OPF-153" is processed
    Then the operation completes atomically and records an auditable outcome

  @p0 @negative
  Scenario: Replayed or mismatched payment initiation consent is rejected fail-closed with HTTP 403 and audit trail
    Given a malformed or out-of-policy request for "OPF-153"
    When the OPF domain validates the request
    Then it fails closed with an explicit error and zero state corruption

  @audit @hash-chain
  Scenario: Bounded anchored payment audit retention preserves SHA-256 hash-chain integrity across rolling evictions
    Given a payment consent binding audit trail service with max retained entries 8 and max query items 10
    When 14 payment consent binding transitions execute across granted, replay, and denied outcomes
    Then retained payment audit entries remain capped at 8, anchor sequence advances past evicted entries, and cryptographic verification passes with head sequence 14

  @audit @tamper-detection
  Scenario: Tampering with a mid-chain payment audit record is pinpointed by the cryptographic verification report
    Given a tampered payment consent binding audit chain where entry sequence 2 has a mutated reasonCode
    When the payment cryptographic audit trail verification report is requested for the consent
    Then payment audit verification fails closed with chainVerified false, firstBrokenSequence 2, and explicit integrity failure detail

  @audit @bounded-query
  Scenario: Filtered cursor-paginated payment audit queries enforce outcome, idempotencyKey, interactionId, limit bounds, and query kill switch without halting audit writes
    Given a payment consent binding audit trail service with max retained entries 64 and max query items 3
    When granted, replay, and denied payment transitions are queried by outcome, idempotencyKey, and cursor afterSequence and when the payment audit query kill switch is disabled
    Then payment audit pages respect cursor order and truncation flags, out-of-bounds limits fail closed, and payment audit writes continue unbroken while queries return disabled

  @audit @io-budget
  Scenario: Indexed per-consent payment audit queries satisfy O(1) lookup, bounded retention, zero repository reads on query, zero filesystem scans, and latency gates
    Given a payment consent binding audit trail service with max retained entries 32 and max query items 16
    When 48 payment binding transitions and 32 concurrent filtered payment audit queries and verifications execute under the bounded repository IO probe
    Then retained payment audit entries remain capped at 32, payment audit queries execute with zero consent repository reads and zero filesystem scans, and payment audit burst completes within 500 ms
