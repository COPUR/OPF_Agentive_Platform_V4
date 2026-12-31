@OPF-70 @UC-OPF-BACKLOG @OPF-FS-BACKLOG @OPF-F-70 @kaneo-backlog @mvp3
Feature: [UAE-OF] Centralised Authentication and Authorisation Platform (CAAP) operations on Ozone Connect
  As a CAAP-adopting LFI operating Ozone Connect in OPF V4
  I want to expose Nebras CAAP v2.1 registration, consent augment/validate, user challenge, PII decrypt, and account/policy listing endpoints
  So that Nebras CAAP can authenticate customers and approve consents fail-closed with deterministic idempotency

  @happy
  Scenario: CAAP-adopting LFI executes all ten Ozone Connect CAAP v2.1 operations end to end
    Given a CAAP-adopting LFI context for customer "cust-caap-01" and consent "c-caap-001" with accounts and policies
    When CAAP registers customer "cust-caap-01", decrypts JWE PII, lists holdings, augments consent "c-caap-001", and completes the user challenge
    Then consent "c-caap-001" validates as "Authorised" with the selected accounts and policies and deregistration succeeds cleanly

  @negative
  Scenario: Failed or expired CAAP user challenges fail closed without authorising the consent
    Given a CAAP-adopting LFI context for customer "cust-caap-02" and consent "c-caap-002" with accounts and policies
    When CAAP initialises a user challenge for consent "c-caap-002" that expires or fails verification
    Then CAAP challenge completion and consent validation fail closed with explicit CAAP error codes and consent "c-caap-002" stays "AwaitingAuthorisation"

  @idempotency
  Scenario: Replaying CAAP operations with the same Idempotency-Key returns the original result without duplicate state
    Given a CAAP-adopting LFI context for customer "cust-caap-03" and consent "c-caap-003" with accounts and policies
    When CAAP replays registration initialise with Idempotency-Key "idem-caap-reg-03" and tests a conflicting payload on the same key
    Then the identical replay returns the original registration ID with zero duplicate records and the conflicting replay is rejected with error code "CAAP_IDEMPOTENCY_CONFLICT"
