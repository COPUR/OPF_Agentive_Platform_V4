@OPF-141 @UC-OPF-BACKLOG @OPF-FS-BACKLOG @OPF-F-141 @kaneo-backlog @mvp3
Feature: [UAE-OF] Ozone Connect: mandatory IP allowlist for API Hub egress IPs + pen-test security validation
  As the owner of the OPF backlog
  I want Kaneo card OPF-141 delivered as specified
  So that the queued card leaves the backlog with verified behaviour

  @happy @p0
  Scenario: Ozone Connect edge accepts verified pre-production API Hub AISP traffic with SHA-256 audit proof
    Given the OPF Ozone Connect edge policy in pre-production with origin isolation enabled
    When an AISP accounts request arrives from allowlisted API Hub IP "20.233.146.165" via verified Kong SPIFFE edge with C4 certificate
    Then the Ozone Connect edge admits the request with reason "ALLOWED_API_HUB_EGRESS" and a verified SHA-256 audit chain

  @negative @p0
  Scenario: Ozone Connect edge rejects unallowlisted external source with zero validation state mutation
    Given an external caller from unallowlisted IP "203.0.113.19" presenting a Trust Framework certificate to pre-production Ozone Connect
    When the Ozone Connect edge policy evaluates the request
    Then the request is rejected with "SOURCE_IP_NOT_ALLOWLISTED" and HTTP 403 while writing zero validation report state

  @idempotency @p0
  Scenario: Replaying an Ozone Connect production Security Validation run returns the original report without duplicates
    Given a production Ozone Connect Security Validation run already completed with idempotency key "idem-opf141-bdd-1"
    When the identical production Security Validation run is replayed with "idem-opf141-bdd-1"
    Then the original Security Validation report is returned as an idempotent replay with zero duplicate reports or audit entries

  @ozone-allowlist @happy
  Scenario: Pre-production Ozone Connect connection from API Hub egress IP with C4 certificate is accepted
    Given the OPF Ozone Connect endpoints in pre-production
    When a connection arrives from "20.233.146.165" with a valid API Hub C4 certificate
    Then it is accepted with a verified SHA-256 audit entry

  @ozone-allowlist @negative
  Scenario: Non-allowlisted external source address is blocked even with a valid Trust Framework certificate
    Given the OPF Ozone Connect endpoints in pre-production
    When a connection arrives from "198.51.100.77" with a valid Trust Framework certificate
    Then it is blocked before application processing with zero downstream state mutation

  @ozone-allowlist @spoofing
  Scenario: X-Forwarded-For spoofing an allowlisted API Hub IP from a non-allowlisted source is blocked
    Given a request carrying X-Forwarded-For set to "20.233.146.165" from non-allowlisted source "198.51.100.88"
    When it reaches the Ozone Connect edge
    Then it is blocked based on the real source address and audited as spoofing rejected

  @ozone-allowlist @origin
  Scenario: Direct origin access bypassing the edge gateway is rejected as unreachable
    Given an edge gateway enforces the Ozone Connect IP allowlist
    When the origin is called directly without verified edge attestation
    Then it is rejected as unreachable before reaching regulated Open Finance handlers

  @ozone-allowlist @config
  Scenario: Single validated config loader refuses to start on missing or malformed allowlist entries
    Given per-environment Ozone Connect IP allowlist configuration
    When the configuration contains a missing or malformed egress IP entry
    Then the single validated config loader refuses to start with a validation failure

  @ozone-allowlist @pentest
  Scenario: Production Security Validation pen-test suite tests 1 to 4 produce documented rejections idempotently
    Given the Ozone Connect production Security Validation harness for "20.233.220.125"
    When Security Validation tests 1 to 4 are executed with an idempotency key and replayed
    Then each test produces the documented rejection and re-running returns the identical report without duplicate audit state
