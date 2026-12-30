@OPF-80 @UC-OPF-04 @OPF-FS-BDD-01 @OPF-F-BDD-01
Feature: OPF Open Finance MVP-3 Cumulative Acceptance Journeys

  @OF-J1 @mvp
  Scenario: OF-J1 agent onboarding, AIS accounts, balances, transactions and instant revocation
    Given the OPF Open Finance journey context is initialized for journey "OF-J1"
    When the agent completes onboarding, fetches AIS accounts and balances, and revokes consent
    Then the journey "OF-J1" completes with status "REVOKED" and zero audit violations

  @OF-J2-REVOKE @mvp2
  Scenario: OF-J2-REVOKE instant consent revocation blocks subsequent API calls
    Given the OPF Open Finance journey context is initialized for journey "OF-J2-REVOKE"
    When an active consent is revoked and a subsequent resource request is attempted
    Then the journey "OF-J2-REVOKE" completes with status "BLOCKED_AFTER_REVOKE" and zero audit violations

  @OF-J2 @mvp3
  Scenario: OF-J2 bills and subscriptions under VRP consent with cumulative regression
    Given the OPF Open Finance journey context is initialized for journey "OF-J2"
    When a sweeping VRP mandate executes a recurring bill payment within cap limits
    Then the journey "OF-J2" completes with status "SETTLED" and zero audit violations

  @OF-J3 @mvp3
  Scenario: OF-J3 corporate payroll and supplier batch with CoP, hash audit and dual approval
    Given the OPF Open Finance journey context is initialized for journey "OF-J3"
    When a corporate payroll batch passes CoP verification, SHA-256 hash sealing, and dual approval
    Then the journey "OF-J3" completes with status "DISBURSED" and zero audit violations

  @OF-J4 @mvp3
  Scenario: OF-J4 insurance comparison to issuance with JWE premiums and human-only accept
    Given the OPF Open Finance journey context is initialized for journey "OF-J4"
    When JWE-encrypted insurance quotes are compared and accepted by a human policyholder
    Then the journey "OF-J4" completes with status "ISSUED" and zero audit violations

  @OF-J5 @mvp3
  Scenario: OF-J5 FX remittance with Nebras v2.2 quotes, threshold HITL and CAS settlement
    Given the OPF Open Finance journey context is initialized for journey "OF-J5"
    When an FX remittance quote above HITL threshold is approved and settled via CAS
    Then the journey "OF-J5" completes with status "SETTLED_FX" and zero audit violations

  @OF-21 @mvp3
  Scenario: OF-21 signed TPP webhooks with retries, DLQ routing and AsyncAPI 3.0 contract
    Given the OPF Open Finance journey context is initialized for journey "OF-21"
    When a signed webhook event is dispatched with bounded retry and DLQ fallback
    Then the journey "OF-21" completes with status "DELIVERED_SIGNED" and zero audit violations

  @OF-04 @mvp3
  Scenario: OF-04 Trust Framework directory, SSA verification and role-scoped DCR
    Given the OPF Open Finance journey context is initialized for journey "OF-04"
    When a TPP SSA is verified against the Trust Framework directory for role-scoped DCR
    Then the journey "OF-04" completes with status "REGISTERED_DCR" and zero audit violations

  @OF-DASH-UI @mvp3
  Scenario: OF-DASH-UI Open Finance dashboard summary KPIs and CI test health tile
    Given the OPF Open Finance journey context is initialized for journey "OF-DASH-UI"
    When the dashboard summary KPIs and CI test health telemetry are aggregated
    Then the journey "OF-DASH-UI" completes with status "HEALTHY_KPI" and zero audit violations
