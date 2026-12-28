@OPF-84 @UC-OPF-03 @OPF-FS-PLT-02 @OPF-F-PLT-03
Feature: Automated VRP consent expiration monitoring and renewal recommendation outbox

  Scenario: Consent expiring within 7 days emits CONSENT_EXPIRATION_WARNING_EMITTED with renewal recommendation
    Given an authorized VRP consent expiring in 5 days with historical periodic spend 400.00 and 500.00 AED
    When expiration monitoring evaluates the consent under optimistic locking
    Then a transactional outbox event on evt.of.consent.v1 is emitted with status CONSENT_EXPIRATION_WARNING_EMITTED and recommended periodic limit

  Scenario: Consent expiring in 7 or more days does not emit an expiration warning
    Given an authorized VRP consent expiring in 14 days
    When expiration monitoring evaluates the consent
    Then no expiration warning outbox event is emitted

  Scenario: Stale optimistic lock version is rejected with conflict
    Given an authorized VRP consent expiring in 3 days at version 1
    When expiration monitoring is invoked with stale version 0
    Then a VrpStateConflictException is thrown and zero outbox events are written
