@OPF-73 @UC-OPF-BACKLOG @OPF-FS-BACKLOG @OPF-F-73 @kaneo-backlog @mvp3
Feature: [UAE-OF] AML and fraud risk indicators from TPPs and real-time monitoring hooks
  As the LFI Financial Crime, AML/Fraud Operations and Open Finance Payments Lead
  I want TPP-provided AML and fraud risk indicators recorded, scored in real time on the payment hot path, held for step-up or review on high risk, and audit-logged
  So that high-risk TPP-initiated payments are never settled silently while per-endpoint hot-path I/O budgets hold

  @happy
  Scenario: Low-risk TPP payment carrying risk indicators is recorded, evaluated and audited for settlement
    Given the UAE Open Finance v2.1 real-time AML and fraud monitoring engine is active with step-up threshold 50 and review threshold 80
    When TPP "tpp-pay-01" initiates payment "pay-73-low-1" of "350.00" "AED" to "AE070331234567890123456" with idempotency key "idem-73-low-1" and low-risk indicators with score 12, country "AE", and channel "MOBILE_APP"
    Then the AML and fraud decision is "EVALUATED_ALLOW" with settlement permitted, step-up not required, manual review not required, and hot-path IO operations at most 1
    And the recorded risk indicators and SHA-256 hash-chained audit event exist for payment "pay-73-low-1" with verified chain integrity

  @high-risk @step-up
  Scenario: High-risk indicator holds payment for step-up authentication instead of settling silently
    Given the UAE Open Finance v2.1 real-time AML and fraud monitoring engine is active with step-up threshold 50 and review threshold 80
    When TPP "tpp-pay-01" initiates payment "pay-73-stepup-1" of "12500.00" "AED" to "AE070331234567890123456" with idempotency key "idem-73-stepup-1" carrying velocity anomaly and new beneficiary indicators
    Then the AML and fraud decision is "HELD_STEP_UP_AUTH" with settlement not permitted and step-up authentication required
    And an authorised compliance operator completing step-up verification transitions assessment for "pay-73-stepup-1" to "CLEARED_AFTER_RESPONSE" with settlement permitted and 2 chained audit events

  @high-risk @compliance-review @rbac
  Scenario: Critical AML or takeover indicator holds payment for compliance review and refuses non-operator roles
    Given the UAE Open Finance v2.1 real-time AML and fraud monitoring engine is active with step-up threshold 50 and review threshold 80
    When TPP "tpp-pay-02" initiates payment "pay-73-crit-1" of "4500.00" "AED" to "AE070331234567890123456" with idempotency key "idem-73-crit-1" carrying a sanctions watchlist hit
    Then the AML and fraud decision is "HELD_COMPLIANCE_REVIEW" with settlement not permitted and manual compliance review required
    When a caller with identity type "TPP" and scope "openfinance:payments" attempts to respond to the held AML assessment
    Then the compliance response request is refused with HTTP status 403
    When an authorised compliance operator blocks the held assessment for "pay-73-crit-1" with reason "SANCTIONS_CONFIRMED"
    Then the assessment transitions to "BLOCKED_REJECTED" with settlement not permitted and verified hash-chained audit trail

  @negative
  Scenario: Incomplete or out-of-range risk indicators fail closed with zero partial state
    Given the UAE Open Finance v2.1 real-time AML and fraud monitoring engine is active with step-up threshold 50 and review threshold 80
    When TPP "tpp-pay-01" submits a payment risk evaluation with invalid risk score 150 and blank payment identifier
    Then AML and fraud evaluation fails closed with error code "INVALID_RISK_INDICATORS" and zero assessments are persisted

  @idempotency
  Scenario: Re-evaluating a payment with the same idempotency key does not duplicate assessments or silently settle
    Given the UAE Open Finance v2.1 real-time AML and fraud monitoring engine is active with step-up threshold 50 and review threshold 80
    When TPP "tpp-pay-01" evaluates payment "pay-73-idem-1" twice with idempotency key "idem-73-dup-1" and velocity anomaly indicator
    Then the second evaluation returns the identical held assessment ID with idempotentReplay true and exactly 1 persisted assessment
