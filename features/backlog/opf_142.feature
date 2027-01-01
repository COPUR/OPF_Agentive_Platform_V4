@OPF-142 @UC-OPF-BACKLOG @OPF-FS-BACKLOG @OPF-F-142 @kaneo-backlog @mvp3 @tpp-o3-local
Feature: [UAE-OF] TPP sandbox local O3 functions replacing hosted O3 Utilities (Encrypted PII, PAR Request Object, Client Assertion)
  As a regulated UAE Open Finance TPP conformance engineer
  I want OPF's TPP sandbox tooling and conformance harness to execute Encrypted PII, PAR Request Object JWT, and private_key_jwt Client Assertion locally
  So that TPP v2.1 and v2.2-rc2 journeys run without hosted O3 Utility dependencies and private keys never leave the TPP boundary

  @tpp-o3-local @encrypted-pii @happy @p0
  Scenario: Prepare Encrypted PII locally wraps UAE creditor IBAN, UserName and TradingName in a verifiable nested PS256 JWS and RSA-OAEP-256 A256GCM JWE
    Given the OPF TPP sandbox local O3 toolkit configured for Nebras spec release "v2.2-rc2" with issuer "https://auth1.altareq1.sandbox.example.test"
    When the TPP prepares local Encrypted PII for creditor IBAN "AE070331234567890123456", user name "Al Tariq Treasury Ops" and trading name "Al Tariq Retail LLC"
    Then a 5-part RSA-OAEP-256 A256GCM compact JWE wrapping a PS256 signed JWT is produced locally with zero hosted O3 calls and verifies cleanly

  @tpp-o3-local @par-request-object @happy @p0
  Scenario: Prepare request object JWT for PAR endpoint signs PS256 claims with aud equal to issuer, bounded iat/nbf/exp window and embedded encrypted PII
    Given the OPF TPP sandbox local O3 toolkit configured for Nebras spec release "v2.1" with issuer "https://auth1.altareq1.sandbox.example.test"
    When the TPP prepares a local PAR Request Object JWT for client "tpp-nebras-sandbox-01" with consent "cns-uae-par-001" and creditor IBAN "AE260211000000230064016"
    Then the PS256 Request Object JWT contains aud equal to issuer, valid iat, nbf and exp bounds, PKCE S256 challenge and embedded encrypted PII with zero hosted O3 calls

  @tpp-o3-local @client-assertion @happy @p0
  Scenario: Prepare Client Assertion signs private_key_jwt locally with PS256, iss matching sub and aud matching issuer
    Given the OPF TPP sandbox local O3 toolkit configured for Nebras spec release "v2.2-rc2" with issuer "https://auth1.altareq1.sandbox.example.test"
    When the TPP prepares a local private_key_jwt Client Assertion for client "tpp-nebras-sandbox-01" with signing kid "tpp-sig-kid-2026"
    Then the PS256 Client Assertion JWT binds iss and sub to "tpp-nebras-sandbox-01", sets aud to issuer, and verifies with bounded expiry

  @tpp-o3-local @conformance-bundle @happy @p0
  Scenario: Complete TPP sandbox local O3 bundle executes all three Postman pre-request steps with verified SHA-256 audit proof
    Given the OPF TPP sandbox local O3 toolkit configured for Nebras spec release "v2.2-rc2" with issuer "https://auth1.altareq1.sandbox.example.test"
    When the TPP executes the complete local O3 preparation bundle with idempotency key "idem-o3-local-bundle-001"
    Then steps "PREPARE_ENCRYPTED_PII", "PREPARE_PAR_REQUEST_OBJECT" and "PREPARE_CLIENT_ASSERTION" complete locally with zero hosted O3 calls and a verified SHA-256 audit entry

  @tpp-o3-local @hosted-o3-blocked @negative @p0
  Scenario: Attempting to invoke deprecated hosted O3 Utility endpoints fails closed with zero persisted state
    Given the OPF TPP sandbox local O3 toolkit configured for Nebras spec release "v2.2-rc2" with issuer "https://auth1.altareq1.sandbox.example.test"
    When a TPP request attempts to route signing or encryption through deprecated hosted O3 utility endpoint "https://sandbox.o3.example.test/o3/v1.0/message-signature"
    Then it is rejected fail-closed with "HOSTED_O3_UTILITIES_DEPRECATED_LOCAL_ONLY" and zero preparation state is persisted

  @tpp-o3-local @validation @negative @p0
  Scenario: Invalid UAE creditor IBAN or missing UserName and TradingName fails closed with explicit error and zero partial state
    Given the OPF TPP sandbox local O3 toolkit configured for Nebras spec release "v2.1" with issuer "https://auth1.altareq1.sandbox.example.test"
    When a TPP local O3 preparation request submits invalid UAE creditor IBAN "AE990331234567890123456" with blank trading name
    Then it is rejected fail-closed with "INVALID_UAE_CREDITOR_IBAN" and zero preparation state is persisted

  @tpp-o3-local @idempotency @p0
  Scenario: Replaying an identical TPP local O3 bundle preparation returns the original artifacts without duplicate audit entries
    Given a TPP local O3 bundle was already prepared with idempotency key "idem-o3-local-replay-001"
    When the identical TPP local O3 preparation request is replayed with "idem-o3-local-replay-001"
    Then the original local O3 artifacts are returned marked as an idempotent replay with zero duplicate preparation records or audit entries

  @tpp-o3-local @config @negative
  Scenario: Single validated TPP sandbox config loader refuses to start when hosted O3 Utilities are enabled or issuer is non-HTTPS
    Given per-environment TPP sandbox local O3 configuration
    When hosted O3 utility rejection is disabled or default issuer uses insecure HTTP
    Then the single validated TPP sandbox config loader refuses to start with a validation failure

  @tpp-o3-local @io-budget
  Scenario: TPP sandbox local O3 store enforces bounded history, O(1) idempotency lookup, latency budget and zero filesystem scans
    Given the OPF TPP sandbox local O3 toolkit configured with max items cap 50
    When 60 unique local O3 bundle preparations are submitted and recent history is queried
    Then stored queries remain bounded at 50 items within the 250 ms latency budget with constant-time idempotency lookup and zero filesystem scans
