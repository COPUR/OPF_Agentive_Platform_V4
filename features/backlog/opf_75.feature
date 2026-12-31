@OPF-75 @UC-OPF-BACKLOG @OPF-FS-BACKLOG @OPF-F-75 @kaneo-backlog @mvp3
Feature: [UAE-OF] Service levels, availability, response time and data-quality monitoring for Ozone Connect
  As the Open Finance platform reliability lead and LFI release operator
  I want synthetic and live Ozone Connect traffic measured against published UAE Open Finance v2.1 service levels with automatic staged-rollout rollback on breach
  So that availability, p95 response time, error rate and data-quality compliance are continuously reported and faulty releases roll back automatically

  @happy
  Scenario: Synthetic and live Ozone Connect traffic within published service levels reports compliant metrics
    Given the UAE Open Finance v2.1 Ozone Connect service-level monitor is configured with min availability 99.5, max p95 750 ms, max error rate 0.5, and min data quality 99.9
    When 100 synthetic and 100 live Ozone Connect traffic samples complete on "GET /hello-mtls" and "GET /open-banking/v3.1/aisp/accounts" with status 200, latency 120 ms, and valid data quality
    Then zero storage queries were executed on the hot path while recording the 200 samples
    When an authorised operator evaluates the Ozone Connect service-level report
    Then the report is overall compliant with 200 total samples, 100 synthetic samples, 100 live samples, availability 100.0, p95 120 ms, error rate 0.0, data quality 100.0, and 0 alerts

  @breach @rollback
  Scenario: Service-level breach during an active staged release raises a CRITICAL alert and rolls back automatically
    Given the UAE Open Finance v2.1 Ozone Connect service-level monitor has active release "rel-2026-12-rc1" at rollout stage "STAGE_10_PCT"
    When 10 synthetic and 10 live traffic samples on "POST /open-banking/v3.1/pisp/payments" record 4 HTTP 503 failures, p95 latency 980 ms, and 2 data-quality schema failures
    And an authorised operator evaluates the Ozone Connect service-level report with idempotency key "eval-breach-1"
    Then the report is non-compliant with breached metrics "AVAILABILITY,P95_RESPONSE_TIME,ERROR_RATE,DATA_QUALITY"
    And 1 CRITICAL alert is raised with automatic rollback triggered from "STAGE_10_PCT" to "ROLLED_BACK" and release feature flag disabled

  @rbac @negative
  Scenario: Non-operator roles and invalid inputs fail closed with zero partial state
    Given the UAE Open Finance v2.1 Ozone Connect service-level monitor is configured with min availability 99.5, max p95 750 ms, max error rate 0.5, and min data quality 99.9
    When an invalid traffic sample with blank endpoint or negative latency is submitted
    Then sample ingestion fails closed with error code "INVALID_OZONE_SAMPLE" and zero partial samples are stored
    When a caller with identity type "TPP" and scope "portal:tpp.apply" requests the Ozone Connect service-level report
    Then the service-level report request is refused with HTTP status 403

  @idempotency
  Scenario: Re-submitting duplicate traffic samples or repeating breach evaluation does not duplicate samples, alerts or rollbacks
    Given the UAE Open Finance v2.1 Ozone Connect service-level monitor has active release "rel-2026-12-idem" at rollout stage "STAGE_1_PCT"
    When traffic sample "smp-75-idem-1" on "GET /echo-cert" with HTTP 503 and latency 910 ms is submitted twice
    And an authorised operator evaluates the Ozone Connect service-level report twice with idempotency key "eval-idem-75"
    Then the second sample submission is flagged as a duplicate and total recorded samples remain 1 with exactly 1 alert and rollout stage "ROLLED_BACK"
