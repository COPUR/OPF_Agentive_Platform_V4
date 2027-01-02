@OPF-139 @UC-OPF-03 @OPF-FS-03 @OPF-F11 @ba-mvp @mvp3
Feature: Open Finance consent scope validation and fail-closed token enforcement: concurrency (follow-up 7)
  As the owner operating the OPF delivery stream
  I want Open Finance consent scope validation and fail-closed token enforcement: concurrency (follow-up 7)
  So that Open Finance agentive platform consent, account, and payment journeys remain linearizable and fail-closed under concurrent load and revocation

  @p0 @happy
  Scenario: Concurrent Open Finance consent scope enforcement requests preserve linearizable CAS versioning and unbroken hash-chained audit trail
    Given the OPF service domain follows choreography reference "docs/system_architecture_v4.md"
    When a valid domain request for "OPF-139" is processed
    Then the operation completes atomically and records an auditable outcome

  @p0 @negative
  Scenario: Stale consent version or concurrent revocation during scope enforcement fails closed with HTTP 409 or 403 and zero state corruption
    Given a malformed or out-of-policy request for "OPF-139"
    When the OPF domain validates the request
    Then it fails closed with an explicit error and zero state corruption

  @concurrency @linearizable
  Scenario: Concurrent AISP balance scope enforcements racing against atomic consent revocation remain strictly linearizable
    Given an authorised Open Finance consent at version 1 with scopes "accounts balances"
    When 16 concurrent scope enforcement calls race against an atomic revocation at version 1
    Then the consent reaches version 2 in status "REVOKED" with zero post-revocation grants and a verified SHA-256 audit chain

  @concurrency @cas-conflict
  Scenario: Stale optimistic concurrency version fails closed with conflict and preserves committed consent state
    Given an authorised Open Finance consent at version 1 with scopes "accounts balances"
    When a scope enforcement request arrives with stale expected version 0
    Then the request is rejected fail-closed with conflict reason "CONSENT_VERSION_CONFLICT" and version 1 stays intact

  @concurrency @io-budget
  Scenario: Concurrent consent scope enforcement satisfies bounded IO budget gates with zero filesystem scans and no N+1 queries
    Given an authorised Open Finance consent at version 1 with scopes "accounts balances"
    When 32 concurrent balance scope checks execute under the bounded repository IO probe
    Then each request performs at most 1 repository read with zero filesystem scans and completes within 500 ms
