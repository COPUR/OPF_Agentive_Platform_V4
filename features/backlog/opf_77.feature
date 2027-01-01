@OPF-77 @UC-OPF-BACKLOG @OPF-FS-BACKLOG @OPF-F-77 @kaneo-backlog @mvp3
Feature: [UAE-OF] Project Aperta: cross-border open finance interoperability (roadmap)
  As the owner of the OPF backlog
  I want Kaneo card OPF-77 delivered as specified
  So that the queued card leaves the backlog with verified behaviour

  @happy @p0
  Scenario: Project Aperta roadmap registers a complete cross-border design note and holds runtime implementation pending public spec
    Given the OPF Project Aperta roadmap governance service in announced specification mode
    When a complete Project Aperta cross-border design note is registered and evaluated in design-only refinement mode
    Then all 3 cross-border extension mappings are persisted with implementation held at "DESIGN_NOTE_ONLY_NO_PUBLIC_SPEC" and verified SHA-256 audit chain

  @negative @p0
  Scenario: Project Aperta roadmap rejects an unratified cross-border implementation refinement with zero persisted note state
    Given a Project Aperta refinement request attempting to start cross-border runtime implementation without a ratified specification
    When the Project Aperta roadmap governance service evaluates that refinement request
    Then the refinement is rejected with "SPECIFICATION_REQUIRED_BEFORE_IMPLEMENTATION" and HTTP 409 with zero persisted design-note state

  @idempotency @p0
  Scenario: Replaying a Project Aperta design note submission for AE-CBUAE and HK-HKMA returns the original record without duplicates
    Given a Project Aperta design note for jurisdictions "AE-CBUAE" and "HK-HKMA" was registered with idempotency key "idem-opf77-card-idem"
    When the identical Project Aperta design note submission is replayed with "idem-opf77-card-idem"
    Then the original Project Aperta design note is returned as an idempotent replay with zero duplicate records or audit entries

  @aperta-roadmap @design-note @happy
  Scenario: Published Project Aperta findings map cross-border consent, identity and payment-initiation differences to OPF extension points
    Given the published BIS Innovation Hub and CBUAE Project Aperta findings
    When a Project Aperta design note is registered with idempotency key "idem-aperta-design-001"
    Then it maps cross-border "CONSENT", "IDENTITY" and "PAYMENT_INITIATION" differences to verified OPF extension points with a SHA-256 audit entry

  @aperta-roadmap @spec-gate @negative
  Scenario: Refining Project Aperta card without a public technical specification blocks runtime implementation
    Given no public technical specification exists for Project Aperta cross-border protocol
    When the Project Aperta card is refined to start cross-border runtime implementation
    Then no implementation is started without a specification and the request is rejected fail-closed with "SPECIFICATION_REQUIRED_BEFORE_IMPLEMENTATION"

  @aperta-roadmap @design-note @negative
  Scenario: Incomplete design note missing consent, identity or payment-initiation mapping fails closed
    Given a Project Aperta design note submission missing the "PAYMENT_INITIATION" extension mapping
    When the design note is evaluated by the Aperta roadmap governance service
    Then it is rejected with "INCOMPLETE_EXTENSION_POINT_MAPPING" and zero design-note state is persisted

  @aperta-roadmap @config @negative
  Scenario: Single validated config loader refuses to start when cross-border implementation is enabled without a ratified specification URI
    Given per-environment Project Aperta roadmap configuration
    When cross-border runtime implementation is enabled without a ratified specification URI and SHA-256 digest
    Then the single validated Aperta config loader refuses to start with a validation failure

  @aperta-roadmap @idempotency
  Scenario: Replaying an identical Project Aperta design note registration returns the original note without duplicate audit entries
    Given a Project Aperta design note was registered with idempotency key "idem-aperta-replay-001"
    When the identical Project Aperta design note registration is replayed with "idem-aperta-replay-001"
    Then the original design note is returned marked as an idempotent replay with zero duplicate records or audit entries
