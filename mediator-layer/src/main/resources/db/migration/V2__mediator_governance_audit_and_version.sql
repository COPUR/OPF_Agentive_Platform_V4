-- OPF-81: RULE-DB-14 role split (NOSUPERUSER, NOBYPASSRLS), RULE-DB-09 @Version column, RULE-SEC-10 pgAudit readiness.
DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'opf_mediator_dml') THEN
        CREATE ROLE opf_mediator_dml NOLOGIN NOSUPERUSER NOBYPASSRLS;
    END IF;
END
$$;

GRANT SELECT, INSERT, UPDATE, DELETE ON TABLE mediator_payment_commands, mediator_outbox_events TO opf_mediator_dml;

ALTER TABLE mediator_payment_commands
    ADD COLUMN IF NOT EXISTS version BIGINT NOT NULL DEFAULT 0;

-- RULE-SEC-10: pgAudit extension is enabled in managed PostgreSQL clusters (pgaudit.log = 'write, ddl');
-- JPA ComplianceAuditEntityListener (@PrePersist/@PreUpdate) provides application-layer compliance audit in all environments.
