@OPF-74 @UC-OPF-BACKLOG @OPF-FS-BACKLOG @OPF-F-74 @kaneo-backlog @mvp3
Feature: [UAE-OF] API usage metering, pricing model and TPP reporting
  As the Open Finance platform operator and developer portal owner
  I want per-TPP, per-endpoint API call metering, UAE Open Finance v2.1 commercial pricing and RBAC-protected TPP billing reports
  So that completed TPP API calls are aggregated asynchronously with zero hot-path queries and billing period reports are exposed only to authorised operators

  @happy
  Scenario: Completed TPP API calls are aggregated asynchronously with zero hot-path queries and reported with UAE-OF fees
    Given the UAE Open Finance v2.1 API usage metering engine is configured for billing period "2026-12"
    When the following completed TPP API calls are emitted from the gateway hot path:
      | eventId   | tppId       | endpoint                                      | outcome      | statusCode | latencyMs |
      | evt-74-01 | tpp-alpha-1 | GET /open-banking/v3.1/aisp/accounts          | SUCCESS      | 200        | 18        |
      | evt-74-02 | tpp-alpha-1 | GET /open-banking/v3.1/aisp/accounts          | SUCCESS      | 200        | 21        |
      | evt-74-03 | tpp-alpha-1 | GET /open-banking/v3.1/aisp/accounts          | CLIENT_ERROR | 400        | 9         |
      | evt-74-04 | tpp-alpha-1 | POST /open-banking/v3.1/pisp/payments         | SUCCESS      | 201        | 34        |
      | evt-74-05 | tpp-alpha-1 | POST /open-banking/v3.1/pisp/payments         | SERVER_ERROR | 503        | 45        |
      | evt-74-06 | tpp-beta-2  | POST /open-banking/v3.1/fx/remittances        | SUCCESS      | 201        | 29        |
      | evt-74-07 | tpp-beta-2  | GET /hello-mtls                               | SUCCESS      | 200        | 7         |
    Then zero storage queries were executed on the gateway hot path while queueing the 7 events
    When an authorised operator requests the TPP usage and fee report for billing period "2026-12"
    Then the report is BOOKED in currency "AED" with 7 total calls, 5 billable calls, and total fees of "1000.85"
    And TPP "tpp-alpha-1" shows 5 total calls, 3 billable calls, hub access fee "500.00", variable usage fee "0.35", and total fee "500.35"
    And TPP "tpp-beta-2" shows 2 total calls, 2 billable calls, hub access fee "500.00", variable usage fee "0.50", and total fee "500.50"

  @rbac @negative
  Scenario: Non-operator roles and unauthorized scopes are refused access to TPP billing reports
    Given the UAE Open Finance v2.1 API usage metering engine has aggregated usage for billing period "2026-12"
    When a caller with identity type "TPP" and scope "portal:tpp.apply" requests the billing report for "2026-12"
    Then the report request is refused with HTTP status 403
    When a caller with identity type "CUSTOMER" and scope "internal:metering.read" requests the billing report for "2026-12"
    Then the report request is refused with HTTP status 403
    When a caller with identity type "AGENT_FTE" and scope "internal:metering.read" requests the billing report for "2026-12"
    Then the report request is refused with HTTP status 403

  @negative
  Scenario: Invalid metering input or malformed billing period fails closed with zero partial state
    Given the UAE Open Finance v2.1 API usage metering engine is configured for billing period "2026-12"
    When an invalid completed API call with blank TPP identifier or malformed billing period "2026-13" is submitted
    Then metering ingestion fails closed with error code "INVALID_METERING_EVENT" and zero partial usage state is written

  @idempotency
  Scenario: Re-emitting an already metered API call completion event does not duplicate usage counts or fees
    Given the UAE Open Finance v2.1 API usage metering engine is configured for billing period "2026-12"
    When completed API call "evt-74-idem-1" for TPP "tpp-alpha-1" on "POST /open-banking/v3.1/vrp/payments" is emitted twice
    Then the second emission is flagged as a duplicate with zero hot-path queries and TPP "tpp-alpha-1" is billed once at "500.25" AED
