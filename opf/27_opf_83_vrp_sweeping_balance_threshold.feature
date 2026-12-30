@OPF-83 @UC-OPF-03 @OPF-FS-PLT-02 @OPF-F-PLT-03
Feature: Automated VRP sweeping payment triggers based on target account balance thresholds

  Scenario: Automated VRP sweep triggers when target account balance falls below threshold under optimistic locking
    Given an authorized VRP mandate with periodic ceiling 1000.00 AED and target balance threshold 500.00 AED
    When the target account balance is 350.00 AED and a sweep of 150.00 AED is evaluated
    Then the sweep executes under optimistic locking and emits evt.of.consent.v1 with status SWEEPING_PAYMENT_INITIATED

  Scenario: Sweeping payment exceeding registered VRP periodic ceiling is rejected without outbox emission
    Given an authorized VRP mandate with periodic ceiling 1000.00 AED and 900.00 AED already swept
    When a sweeping payment of 200.00 AED is requested
    Then the sweeping trigger rejects the payment with VrpLimitExceededException and writes zero outbox events

  Scenario: Target balance at or above threshold does not initiate a sweeping payment
    Given an authorized VRP mandate with target balance threshold 500.00 AED
    When the target account balance is 650.00 AED
    Then no sweeping payment is initiated and no outbox event is emitted
