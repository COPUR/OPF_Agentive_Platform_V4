@OPF-152 @UC-OPF-03 @OPF-FS-03 @OPF-F11 @ba-mvp @mvp3
Feature: Open Finance consent scope validation and fail-closed token enforcement: audit trail (follow-up 15)
  As the owner operating the OPF delivery stream
  I want anchored bounded SHA-256 hash-chained audit retention, tamper-pinpointing cryptographic verification reports, bounded cursor-paginated and filtered audit trail queries, and kill-switch-guarded audit read endpoints for Open Finance consent scope enforcement
  So that Open Finance agentive platform consent, account, and payment journeys record tamper-evident auditable transitions without unbounded memory growth, O(N) scans, or I/O budget violations

  @p0 @happy
  Scenario: The service provides auditable state transitions for Open Finance consent scope validation and fail-closed token enforcement
    Given the OPF service domain follows choreography reference "docs/system_architecture_v4.md"
    When a valid domain request for "OPF-152" is processed
    Then the operation completes atomically and records an auditable outcome

  @p0 @negative
  Scenario: Request exceeding granted consent scope or expired consent is rejected with HTTP 403 and audited
    Given a malformed or out-of-policy request for "OPF-152"
    When the OPF domain validates the request
    Then it fails closed with an explicit error and zero state corruption

  @audit @hash-chain
  Scenario: Bounded anchored audit retention preserves SHA-256 hash-chain integrity across rolling evictions
    Given a consent scope audit trail service with max retained entries 8 and max query items 10
    When 14 consent scope enforcement transitions execute across granted and denied outcomes
    Then retained audit entries remain capped at 8, anchor sequence advances past evicted entries, and cryptographic verification passes with head sequence 14

  @audit @tamper-detection
  Scenario: Tampering with a mid-chain audit entry is pinpointed by the cryptographic verification report
    Given a tampered consent scope audit chain where entry sequence 2 has a mutated reasonCode
    When the cryptographic audit trail verification report is requested for the consent
    Then verification fails closed with chainVerified false, firstBrokenSequence 2, and explicit integrity failure detail

  @audit @bounded-query
  Scenario: Filtered cursor-paginated audit queries enforce outcome, interactionId, limit bounds, and query kill switch without halting audit writes
    Given a consent scope audit trail service with max retained entries 64 and max query items 3
    When granted and denied transitions are queried by outcome, interactionId, and cursor afterSequence and when the audit query kill switch is disabled
    Then filtered pages respect cursor order and truncation flags, out-of-bounds limits fail closed, and audit writes continue unbroken while queries return disabled

  @audit @io-budget
  Scenario: Indexed per-consent audit trail queries satisfy O(1) consent lookup, bounded retention, zero repository reads on query, zero filesystem scans, and latency gates
    Given a consent scope audit trail service with max retained entries 32 and max query items 16
    When 48 enforcement transitions and 32 concurrent filtered audit queries and verifications execute under the bounded repository IO probe
    Then retained audit entries remain capped at 32, audit queries execute with zero consent repository reads and zero filesystem scans, and burst completes within 500 ms
