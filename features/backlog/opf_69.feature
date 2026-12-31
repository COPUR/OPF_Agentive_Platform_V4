@OPF-69 @UC-OPF-BACKLOG @OPF-FS-BACKLOG @OPF-F-69 @kaneo-backlog @mvp3
Feature: [UAE-OF] BioPay biometric payments (upcoming draft): BPIP instrument query and ICP identity token
  As the OPF Open Finance architecture owner evaluating UAE BioPay v2.2-alpha1 draft standards
  I want a verified BioPay design note, OpenAPI 3.1 contract stub, and fail-closed POST /instrument-query stub
  So that signed and encrypted ICP identity token flows across instant payments, CBDC, and national card rails are modelled with zero biometric storage or logging

  @happy
  Scenario: BioPay design note, OpenAPI 3.1 contract stub, and signed encrypted POST /instrument-query succeed for a BPIP with biometric-payments role
    Given the UAE BioPay v2.2-alpha1 draft design note, OpenAPI 3.1 stub, and an authorised BPIP with role "biometric-payments"
    When the BioPay draft artifacts are verified and the BPIP submits a signed and encrypted "POST /instrument-query" with an ICP identity token
    Then the draft contract models signed and encrypted payloads across instant payments, CBDC, and national card rails with zero biometric data stored or logged

  @negative
  Scenario: A BPIP without the biometric-payments role or a payload containing raw biometric data fails closed
    Given a BPIP caller lacking the "biometric-payments" role and a candidate request containing raw biometric template data
    When "POST /instrument-query" evaluates the unauthorised BPIP and the raw biometric payload
    Then both requests fail closed with explicit error codes "BIOPAY_ROLE_FORBIDDEN" and "BIOPAY_BIOMETRIC_DATA_FORBIDDEN" and zero partial state is written

  @idempotency
  Scenario: Re-running BioPay draft verification and replaying POST /instrument-query with the same Idempotency-Key is deterministic with zero duplicate state
    Given the UAE BioPay v2.2-alpha1 draft design note, OpenAPI 3.1 stub, and an authorised BPIP with role "biometric-payments"
    When the BioPay draft verification and "POST /instrument-query" with Idempotency-Key "idem-biopay-01" run twice
    Then both artifact digests and query responses are identical with zero duplicate records and a conflicting replay fails with "BIOPAY_IDEMPOTENCY_CONFLICT"
