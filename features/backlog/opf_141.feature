@OPF-141 @UC-OPF-BACKLOG @OPF-FS-BACKLOG @OPF-F-141 @kaneo-backlog @mvp3
Feature: [UAE-OF] Ozone Connect: mandatory IP allowlist for API Hub egress IPs + pen-test security validation
  As the owner of the OPF backlog
  I want Kaneo card OPF-141 delivered as specified
  So that the queued card leaves the backlog with verified behaviour

  @happy @p0
  Scenario: OPF-141 is implemented as described
    Given the repository COPUR/OPF_Agentive_Platform_V4 at main
    When the change for "[UAE-OF] Ozone Connect: mandatory IP allowlist for API Hub egress IPs + pen-test security validation" is applied
    Then the acceptance checks for OPF-141 pass and a pull request to main is opened

  @negative @p0
  Scenario: Invalid or incomplete input for OPF-141 fails closed
    Given an input that violates the rules of "[UAE-OF] Ozone Connect: mandatory IP allowlist for API Hub egress IPs + pen-test security validation"
    When the change handles that input
    Then it is rejected with an explicit error and no partial state is written

  @idempotency @p0
  Scenario: Re-running OPF-141 does not duplicate effects
    Given the change for OPF-141 was already applied
    When the same operation runs again
    Then the result is unchanged and no duplicate record, file or pull request is created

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
