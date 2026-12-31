@OPF-71 @UC-OPF-BACKLOG @OPF-FS-BACKLOG @OPF-F-71 @kaneo-backlog @mvp3
Feature: [UAE-OF] Consent events and actions (Ozone Connect validate, augment, post/patch events)
  As an LFI exposing Ozone Connect v2.1 consent actions and lifecycle event endpoints to the API Hub
  I want to validate and augment consents and process created, authorised, rejected, expired, and revoked events idempotently
  So that unsupported consents are rejected with clear reasons, local consent state stays consistent, and evt.of.consent.v1 outbox events are emitted without duplicates

  @happy
  Scenario: API Hub validates, augments, and delivers created, authorised, and revoked consent lifecycle events with internal outbox emission
    Given an Ozone Connect v2.1 LFI consent events service for consent "c-evt-71" and TPP "tpp-nebras-01"
    When the API Hub calls "POST /consent/action/validate", "POST /consent/action/augment", "POST /consent/event", and "PATCH /consent/event/{consentId}" across consent lifecycle states
    Then supported consents are accepted, local consent state transitions cleanly, and internal outbox events are emitted on topic "evt.of.consent.v1"

  @negative
  Scenario: Unsupported consent validation requests and illegal consent lifecycle transitions fail closed with clear reasons
    Given an Ozone Connect v2.1 LFI consent events service for consent "c-evt-neg-71" and TPP "tpp-nebras-01"
    When the API Hub submits an unsupported consent to "POST /consent/action/validate" and attempts an illegal lifecycle transition on a revoked consent
    Then validation returns rejected status with reason code "UNSUPPORTED_PERMISSION" and the illegal transition fails closed with "CONSENT_EVENT_INVALID_TRANSITION" and zero outbox emission

  @idempotency
  Scenario: Duplicate consent event deliveries are deduplicated with zero duplicate outbox events and payload conflicts fail closed
    Given an Ozone Connect v2.1 LFI consent events service for consent "c-evt-idem-71" and TPP "tpp-nebras-01"
    When the API Hub delivers event "evt-dup-01" twice via "POST /consent/event" and sends a conflicting payload with the same event ID
    Then the duplicate delivery returns the original record with duplicate flag true and exactly one "evt.of.consent.v1" outbox event while the conflicting payload fails with "CONSENT_EVENT_DUPLICATE_CONFLICT"
