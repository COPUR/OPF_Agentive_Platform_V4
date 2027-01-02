@OPF-151 @UC-OPF-03 @OPF-FS-03 @OPF-F11 @ba-mvp @mvp3
Feature: Open Finance payment initiation consent binding and replay protection: idempotency (follow-up 14)
  As the owner operating the OPF delivery stream
  I want client-scoped payment initiation idempotency, canonical SHA-256 payload fingerprinting, bounded LRU ledger storage with TTL expiry, reservation token ownership, fail-closed single-use consent replay protection, and client-isolated ledger inspection
  So that Open Finance agentive platform consent, account, and payment journeys handle payment retries atomically without duplicate disbursements, cross-client leakage, or I/O budget violations

  @p0 @happy
  Scenario: The service provides idempotent handling of repeated requests for Open Finance payment initiation consent binding and replay protection
    Given the OPF service domain follows choreography reference "docs/system_architecture_v4.md"
    When a valid domain request for "OPF-151" is processed
    Then the operation completes atomically and records an auditable outcome

  @p0 @negative
  Scenario: Replayed or mismatched payment initiation consent is rejected fail-closed with HTTP 403 and audit trail
    Given a malformed or out-of-policy request for "OPF-151"
    When the OPF domain validates the request
    Then it fails closed with an explicit error and zero state corruption

  @idempotency @replay
  Scenario: Repeated payment initiation with matching Idempotency-Key returns deterministic replay without duplicate binding or extra consent reads
    Given an idempotent Open Finance payment consent binding service with max entries 64 and TTL 3600 seconds
    When an authorised payment initiation is submitted and retried with an identical Idempotency-Key and canonical payload
    Then the retry returns a deterministic idempotent replay with identical paymentId, zero duplicate consent reads, replayCount 1, and verified SHA-256 audit integrity

  @idempotency @conflict
  Scenario: Reusing a payment Idempotency-Key with mismatched amount, currency, creditor, or consent fails closed with HTTP 409 conflict and preserves committed state
    Given an idempotent Open Finance payment consent binding service with max entries 64 and TTL 3600 seconds
    When a client commits a payment under key "idem-151-conflict" and reuses the same key with tampered amount or creditor
    Then the conflicting payment reuse fails closed with "IDEMPOTENCY_PAYLOAD_CONFLICT", category "IDEMPOTENCY_CONFLICT", non-retryable, and zero state corruption

  @idempotency @isolation
  Scenario: Cross-client isolation, token consent binding on lookup, single-use replay rejection, and TTL expiry govern payment idempotency records
    Given an idempotent Open Finance payment consent binding service with max entries 64 and TTL 60 seconds
    When another client queries the key, a mismatched consent token queries the key, a consumed consent is replayed with a fresh key, and a committed key expires past TTL
    Then cross-client lookup is empty, mismatched consent lookup fails closed with "CONSENT_TOKEN_MISMATCH", single-use replay fails with "CONSENT_ALREADY_CONSUMED", and expired key is pruned cleanly

  @idempotency @io-budget
  Scenario: Idempotent payment consent binding satisfies bounded LRU capacity, concurrent retry atomicity, repository IO budget, zero filesystem scans, and latency gates
    Given an idempotent Open Finance payment consent binding service with max entries 16 and TTL 3600 seconds
    When 24 unique payment initiations and 24 concurrent identical payment retries execute under the bounded repository IO probe
    Then retained payment idempotency entries remain capped at 16, repository reads stay at most 1 per request with zero filesystem scans, and payment burst completes within 500 ms
