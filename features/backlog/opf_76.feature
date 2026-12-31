@OPF-76 @UC-OPF-BACKLOG @OPF-FS-BACKLOG @OPF-F-76 @kaneo-backlog @mvp3
Feature: [UAE-OF] Multi-segment LFI support for retail, SME and corporate API Hub tenants
  As an Open Finance LFI directory architect and TPP integration lead
  I want separate retail, SME and corporate API Hub tenants per bank with multi-tenant Confirmation of Payee discovery and strict segment-bound consent isolation
  So that TPPs discover the right segment tenant without N+1 queries and segment consents return only accounts of the authorised customer segment

  @happy @discovery
  Scenario: TPP discovers corporate API Hub tenant for a corporate IBAN across retail, SME and corporate LFI tenants
    Given LFI "XBANKAE" runs active API Hub tenants for segments "RETAIL,SME,CORPORATE" with segmented accounts for PSU "psu-holding-01"
    When a TPP discovers Confirmation of Payee and AISP endpoints for corporate IBAN "AE440330000019876543210" at LFI "XBANKAE" without a segment hint
    Then tenant discovery uses strategy "MULTI_TENANT_FALLBACK_SCAN" trying tenants "ten-xbankae-retail,ten-xbankae-sme,ten-xbankae-corporate" in 1 bulk query
    And the selected tenant is "ten-xbankae-corporate" for segment "CORPORATE" with CoP endpoint "https://corporate.hub.xbank.ae/open-finance/v2.1/cop/verify"
    When a TPP discovers endpoints for corporate IBAN "AE440330000019876543210" at LFI "XBANKAE" with explicit segment hint "CORPORATE"
    Then tenant discovery uses strategy "DIRECT_SEGMENT_MATCH" selecting "ten-xbankae-corporate" in 1 bulk query

  @happy @segment-isolation
  Scenario: Segment-specific consent returns only accounts of the authorised segment and blocks cross-segment access
    Given LFI "XBANKAE" runs active API Hub tenants for segments "RETAIL,SME,CORPORATE" with segmented accounts for PSU "psu-holding-01"
    And TPP "tpp-aisp-01" holds an authorised "RETAIL" segment consent for PSU "psu-holding-01" at LFI "XBANKAE"
    When TPP "tpp-aisp-01" requests accounts under that segment consent
    Then only 1 account is returned and every returned account belongs strictly to segment "RETAIL" and tenant "ten-xbankae-retail"
    When TPP "tpp-aisp-01" attempts to override that consent to read "CORPORATE" segment accounts
    Then segment account access fails closed with HTTP status 403 and error code "CROSS_SEGMENT_ACCESS_DENIED"

  @rbac @negative
  Scenario: Non-operator roles and invalid multi-segment tenant inputs fail closed with zero partial state
    Given LFI "XBANKAE" has an empty multi-segment tenant registry
    When an invalid segment tenant registration with blank LFI code or non-HTTPS endpoint is submitted
    Then multi-segment operation fails closed with HTTP status 400 and error code "INVALID_MULTI_SEGMENT_REQUEST" and 0 tenants are stored
    When a caller with identity type "TPP" and scope "openfinance:accounts.read" attempts to register a segment tenant over HTTP
    Then the tenant registration request is refused with HTTP status 403

  @idempotency
  Scenario: Re-registering an LFI segment tenant with the same idempotency key does not duplicate tenant records
    Given LFI "XBANKAE" has an empty multi-segment tenant registry
    When an authorised operator registers the "SME" API Hub tenant for LFI "XBANKAE" twice with idempotency key "idem-76-sme-1"
    Then the second registration is flagged as a duplicate and LFI "XBANKAE" retains exactly 1 registered tenant
