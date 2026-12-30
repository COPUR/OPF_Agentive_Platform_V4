# ADR-RULE-DB-14: Single-Tenant Applicability, Role Split, and Fail-Closed Tenant Guard (`RULE-DB-14` / `RULE-SEC-11`)

- **Status**: Accepted
- **Card**: `OPF-81` (`UC-OPF-06` / `OPF-FS-06` / `OPF-F06`)
- **Decision Date**: 2026-12-27

## Context
`COPUR/OPF_Agentive_Platform_V4` (`mediator-layer`) currently operates as a single-tenant Licensed Financial Institution (LFI) deployment with zero multi-tenant tables in `V1__mediator_payment_outbox.sql`.

## Decision
1. **`RULE-DB-14` Applicability & Role Split**:
   - Even in single-tenant mode, Flyway migration `V2__mediator_governance_audit_and_version.sql` declares a dedicated runtime DML role (`opf_mediator_dml`) with `NOSUPERUSER` and `NOBYPASSRLS`, separated from the DDL migration owner role.
   - **Multi-Tenant Trigger**: If any tenant-scoped table is introduced in the future, it MUST immediately `ENABLE ROW LEVEL SECURITY` and `FORCE ROW LEVEL SECURITY`, enforce fail-closed `USING` and `WITH CHECK` policies via `NULLIF(current_setting('app.current_tenant', true), '')::uuid`, set tenant context exclusively via parameterized `SELECT set_config('app.current_tenant', $1, true)` inside an open transaction (never string-built `SET LOCAL`), and use composite `(tenant_id, id)` primary/foreign keys.
2. **`RULE-SEC-11` Fail-Closed Tenant Resolution**:
   - Because `mediator-layer` is single-tenant, any unsolicited `X-Tenant-Id` HTTP header is rejected fail-closed with `403 Forbidden` by `UnsolicitedTenantHeaderFilter`, and request-scoped tenant context is always cleared in a `finally` block to prevent thread-pool leakage.
3. **`RULE-DB-07` Addendum, `RULE-SEC-10`, `RULE-DB-05`, `RULE-DB-09`, `RULE-K8S-01`**:
   - PostgreSQL connections enforce `sslmode=verify-full`, `prepareThreshold=0`, and PgBouncer `pool_mode = transaction`.
   - Compliance audit trail is enforced via JPA `@EntityListeners(ComplianceAuditEntityListener.class)` (`@PrePersist` / `@PreUpdate`) and `pgAudit` readiness.
   - `spring.jpa.open-in-view: false`, `spring.jpa.hibernate.ddl-auto: validate`, and `@Version` optimistic locking on `PaymentCommandJpaEntity` are enforced.
   - `infrastructure/openshift/02-storage-ai.yaml` pins `postgres-vector` by `@sha256:` digest with `runAsNonRoot: true`.
