@OPF-81 @UC-OPF-06 @OPF-FS-06 @OPF-F06
Feature: OPF golden principles additions

  Scenario: Applicability ADR, role split, pooling, TLS, audit, and v4.0 BLOCKERs apply
    Given docs/architecture_decisions/, mediator-layer configs/migrations, and infrastructure manifests
    When governance checks execute
    Then RULE-DB-14/SEC-11 ADR, NOSUPERUSER NOBYPASSRLS, verify-full, prepareThreshold=0, pool_mode=transaction, pgAudit/JPA audit, open-in-view=false, ddl-auto=validate, @Version, and @sha256: runAsNonRoot apply
