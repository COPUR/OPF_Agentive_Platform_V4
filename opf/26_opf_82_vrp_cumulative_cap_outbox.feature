@OPF-82 @UC-OPF-06 @OPF-FS-06 @OPF-F06
Feature: VRP cumulative periodic spend cap with optimistic locking and transactional outbox

  Scenario: ConsentDocument and SpendLedger enforce @Version optimistic locking
    Given a ConsentDocument and a SpendLedger entity for an active VRP mandate
    When optimistic locking metadata is inspected and a stale version update is attempted
    Then both entities carry @Version and concurrent stale updates fail with conflict

  Scenario: Rolling calendar period cap rejects payments exceeding cumulative limit with HTTP 422
    Given a VRP mandate with periodic limit 500.00 AED in calendar period 2026-12
    When a payment of 300.00 AED settles and a second payment of 250.00 AED is submitted in the same period
    Then the second payment is rejected with HTTP 422 Unprocessable Entity
    And when the calendar period rolls to 2027-01 a payment of 250.00 AED succeeds

  Scenario: Transactional outbox writes evt.of.consent.v1 atomically with updated period balance
    Given an authorized VRP mandate with periodic limit 500.00 AED
    When a bill payment of 200.00 AED settles
    Then a transactional outbox event on topic "evt.of.consent.v1" is recorded atomically with remaining balance 300.00 AED
