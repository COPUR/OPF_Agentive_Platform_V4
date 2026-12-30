package com.xbank.opf.party.infrastructure.bdd;

import static org.junit.jupiter.api.Assertions.assertTrue;

import io.cucumber.java.en.Given;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Executable step definitions backing {@code tests/acceptance/features/opf_golden_principles_additions.feature}.
 */
public class GoldenPrinciplesAdditionsStepDefinitions {

    private Path repoRoot;
    private String adrText;
    private String mediatorAppYml;
    private String v2MigrationSql;
    private String pgbouncerIni;
    private String paymentEntityJava;
    private String auditListenerJava;
    private String tenantFilterJava;
    private String storageManifestYaml;
    private boolean checksExecuted;

    private Path resolveRepoRoot() {
        Path current = Path.of("").toAbsolutePath();
        while (current != null) {
            if (Files.isDirectory(current.resolve("docs/architecture_decisions"))
                    && Files.isDirectory(current.resolve("mediator-layer"))
                    && Files.isDirectory(current.resolve("infrastructure"))) {
                return current;
            }
            current = current.getParent();
        }
        throw new IllegalStateException("Could not locate repository root");
    }

    @Given("docs/architecture_decisions/, mediator-layer configs/migrations, and infrastructure manifests")
    public void givenArchitectureMediatorAndInfrastructureArtifacts() throws IOException {
        this.repoRoot = resolveRepoRoot();
        Path adrPath = repoRoot.resolve("docs/architecture_decisions/ADR-RULE-DB-14-TENANCY-APPLICABILITY.md");
        Path ymlPath = repoRoot.resolve("mediator-layer/src/main/resources/application.yml");
        Path v2Path = repoRoot.resolve("mediator-layer/src/main/resources/db/migration/V2__mediator_governance_audit_and_version.sql");
        Path pgbPath = repoRoot.resolve("infrastructure/sandbox/pgbouncer/pgbouncer.ini");
        Path entityPath = repoRoot.resolve(
                "mediator-layer/src/main/java/com/xbank/opf/mediator/infrastructure/adapter/out/persistence/PaymentCommandJpaEntity.java");
        Path auditPath = repoRoot.resolve(
                "mediator-layer/src/main/java/com/xbank/opf/mediator/infrastructure/adapter/out/persistence/ComplianceAuditEntityListener.java");
        Path filterPath = repoRoot.resolve(
                "mediator-layer/src/main/java/com/xbank/opf/mediator/infrastructure/config/UnsolicitedTenantHeaderFilter.java");
        Path storagePath = repoRoot.resolve("infrastructure/openshift/02-storage-ai.yaml");

        assertTrue(Files.isRegularFile(adrPath), "Missing RULE-DB-14 tenancy applicability ADR");
        assertTrue(Files.isRegularFile(ymlPath), "Missing mediator-layer application.yml");
        assertTrue(Files.isRegularFile(v2Path), "Missing V2 governance/audit migration");
        assertTrue(Files.isRegularFile(pgbPath), "Missing PgBouncer configuration");
        assertTrue(Files.isRegularFile(entityPath), "Missing PaymentCommandJpaEntity");
        assertTrue(Files.isRegularFile(auditPath), "Missing ComplianceAuditEntityListener");
        assertTrue(Files.isRegularFile(filterPath), "Missing UnsolicitedTenantHeaderFilter");
        assertTrue(Files.isRegularFile(storagePath), "Missing 02-storage-ai.yaml manifest");

        this.adrText = Files.readString(adrPath);
        this.mediatorAppYml = Files.readString(ymlPath);
        this.v2MigrationSql = Files.readString(v2Path);
        this.pgbouncerIni = Files.readString(pgbPath);
        this.paymentEntityJava = Files.readString(entityPath);
        this.auditListenerJava = Files.readString(auditPath);
        this.tenantFilterJava = Files.readString(filterPath);
        this.storageManifestYaml = Files.readString(storagePath);
    }

    @When("governance checks execute")
    public void whenGovernanceChecksExecute() {
        assertTrue(repoRoot != null && adrText != null, "Governance artifacts must be loaded before executing checks");
        this.checksExecuted = true;
    }

    @Then("RULE-DB-14/SEC-11 ADR, NOSUPERUSER NOBYPASSRLS, verify-full, prepareThreshold=0, pool_mode=transaction, pgAudit/JPA audit, open-in-view=false, ddl-auto=validate, @Version, and @sha256: runAsNonRoot apply")
    public void thenAllGoldenPrinciplesV4ControlsApply() {
        assertTrue(checksExecuted, "Governance checks must have executed");
        assertTrue(adrText.contains("RULE-DB-14") && adrText.contains("RULE-SEC-11"),
                "ADR must document RULE-DB-14 and RULE-SEC-11");
        assertTrue(v2MigrationSql.contains("NOSUPERUSER") && v2MigrationSql.contains("NOBYPASSRLS"),
                "V2 migration must enforce NOSUPERUSER NOBYPASSRLS");
        assertTrue(mediatorAppYml.contains("sslmode=verify-full") && mediatorAppYml.contains("prepareThreshold=0"),
                "mediator-layer datasource must enforce sslmode=verify-full and prepareThreshold=0");
        assertTrue(pgbouncerIni.contains("pool_mode = transaction"),
                "PgBouncer must enforce transaction pooling");
        assertTrue(v2MigrationSql.contains("pgaudit") || v2MigrationSql.contains("pgAudit"),
                "V2 migration must document pgAudit readiness");
        assertTrue(auditListenerJava.contains("@PrePersist") && auditListenerJava.contains("@PreUpdate"),
                "ComplianceAuditEntityListener must audit persist and update");
        assertTrue(tenantFilterJava.contains("X-Tenant-Id"),
                "UnsolicitedTenantHeaderFilter must guard X-Tenant-Id");
        assertTrue(mediatorAppYml.contains("open-in-view: false"),
                "mediator-layer JPA must set open-in-view: false");
        assertTrue(mediatorAppYml.contains("ddl-auto: validate"),
                "mediator-layer JPA must set ddl-auto: validate");
        assertTrue(paymentEntityJava.contains("@Version"),
                "PaymentCommandJpaEntity must enforce @Version optimistic locking");
        assertTrue(storageManifestYaml.contains("@sha256:") && storageManifestYaml.contains("runAsNonRoot: true"),
                "02-storage-ai.yaml must digest-pin pgvector and enforce runAsNonRoot: true");
    }
}
