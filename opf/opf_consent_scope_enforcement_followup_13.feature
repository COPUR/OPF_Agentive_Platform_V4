@OPF-149 @UC-OPF-03 @OPF-FS-03 @OPF-F11 @ba-mvp @mvp3
Feature: Open Finance consent scope validation and fail-closed token enforcement: idempotency (follow-up 13)
  As the owner operating the OPF delivery stream
  I want client-scoped idempotency, canonical payload fingerprinting, safe replay of scope enforcement and atomic revocation, fail-closed post-revocation checks, and bounded LRU storage for Open Finance consent scope enforcement
  So that Open Finance agentive platform consent, account, and payment journeys handle retries atomically without duplicate side effects, cross-client leakage, or I/O budget violations

  @p0 @happy
  Scenario: The service provides idempotent handling of repeated requests for Open Finance consent scope validation and fail-closed token enforcement
    Given the OPF service domain follows choreography reference "docs/system_architecture_v4.md"
    When a valid domain request for "OPF-149" is processed
    Then the operation completes atomically and records an auditable outcome

  @p0 @negative
  Scenario: Request exceeding granted consent scope or expired consent is rejected with HTTP 403 and audited
    Given a malformed or out-of-policy request for "OPF-149"
    When the OPF domain validates the request
    Then it fails closed with an explicit error and zero state corruption

  @idempotency @replay
  Scenario: Repeated consent scope enforcement and atomic revocation with matching Idempotency-Key return deterministic replays without duplicate side effects
    Given an idempotent Open Finance consent service with max entries 64 and TTL 3600 seconds
    When an authorised balance read and an atomic revocation are each retried with identical Idempotency-Key headers
    Then both retries return deterministic idempotent replays with zero duplicate balance reads, consent version 2, and verified SHA-256 audit integrity

  @idempotency @conflict
  Scenario: Reusing an Idempotency-Key with a mismatched scope, consent, or operation fails closed with conflict and preserves committed state
    Given an idempotent Open Finance consent service with max entries 64 and TTL 3600 seconds
    When a client commits a balance enforcement under key "idem-opf-149-conflict" and reuses the same key for a different scope or revocation
    Then the conflicting reuse fails closed with "IDEMPOTENCY_PAYLOAD_CONFLICT", category "IDEMPOTENCY_CONFLICT", non-retryable, and zero state corruption

  @idempotency @isolation
  Scenario: Client isolation, fail-closed post-revocation enforcement, and TTL expiry govern idempotent consent scope replays
    Given an idempotent Open Finance consent service with max entries 64 and TTL 60 seconds
    When another client reuses the same key, a consent is revoked before a balance retry, and a committed key expires past TTL
    Then cross-client lookup is isolated, post-revocation balance replay fails closed with "CONSENT_REVOKED", and expired keys cleanly re-execute

  @idempotency @io-budget
  Scenario: Idempotent consent scope enforcement satisfies bounded LRU capacity, repository IO budget, zero filesystem scans, and latency gates
    Given an idempotent Open Finance consent service with max entries 16 and TTL 3600 seconds
    When 32 unique keys and 32 concurrent identical revocation retries execute under the bounded repository IO probe
    Then retained idempotency entries remain capped at 16, repository reads stay at most 1 per request with zero filesystem scans, and burst completes within 500 ms
