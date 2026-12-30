package com.xbank.opf.mediator.infrastructure.config;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * Locked acceptance test for OPF_Agentive_Platform_V4 Golden Principles Additions
 * (RULE-DB-14 applicability, RULE-DB-07 addendum, RULE-SEC-10, RULE-SEC-11, RULE-DB-05, RULE-DB-09, RULE-K8S-01).
 */
class GoldenPrinciplesAdditionsLockedTest {

    private static final Pattern SESSION_STATE_BAN = Pattern.compile(
            "(?i)\\b(SET\\s+LOCAL\\s+app\\.|LISTEN\\s+[a-z_]|NOTIFY\\s+[a-z_]|pg_advisory_lock\\s*\\()");

    @Test
    void ruleDb14AndSec11ApplicabilityAdrAndRoleSplitAreRecorded() throws IOException {
        Path root = resolveRepoRoot();
        String adrs = concatMatching(root.resolve("docs/architecture_decisions"), ".md");
        assertTrue(adrs.contains("RULE-DB-14") && adrs.contains("RULE-SEC-11"),
                "RULE-DB-14/SEC-11: applicability ADR under docs/architecture_decisions/ is required");
        String adrsUpper = adrs.toUpperCase(Locale.ROOT);
        assertTrue(adrsUpper.contains("FORCE ROW LEVEL SECURITY")
                        && adrsUpper.contains("NOSUPERUSER")
                        && adrsUpper.contains("NOBYPASSRLS"),
                "RULE-DB-14: ADR must record NOSUPERUSER, NOBYPASSRLS, and FORCE ROW LEVEL SECURITY trigger");

        String migrations = concatMatching(root.resolve("mediator-layer/src/main/resources/db/migration"), ".sql");
        String migUpper = migrations.toUpperCase(Locale.ROOT);
        assertTrue(migUpper.contains("NOSUPERUSER") && migUpper.contains("NOBYPASSRLS"),
                "RULE-DB-14: migrations must declare separate NOSUPERUSER NOBYPASSRLS DML runtime role");
    }

    @Test
    void ruleDb07AddendumPoolingAndTlsVerifyFullAreEnforced() throws IOException {
        Path root = resolveRepoRoot();
        String appYml = readIfPresent(root.resolve("mediator-layer/src/main/resources/application.yml"));
        String infra = appYml
                + "\n" + concatMatching(root.resolve("infrastructure"), ".yml")
                + "\n" + concatMatching(root.resolve("infrastructure"), ".yaml")
                + "\n" + concatMatching(root.resolve("infrastructure"), ".ini");

        assertTrue(infra.contains("verify-full"),
                "RULE-DB-07 addendum: PostgreSQL TLS verify-full must be enforced");
        assertTrue(infra.contains("pool_mode"),
                "RULE-DB-07 addendum: PgBouncer pool_mode = transaction must be configured");
        assertTrue(infra.contains("prepareThreshold=0") || infra.contains("max_prepared_statements"),
                "RULE-DB-07 addendum: prepareThreshold=0 or max_prepared_statements required");

        String javaSrc = concatMatching(root.resolve("mediator-layer/src/main/java"), ".java");
        assertFalse(SESSION_STATE_BAN.matcher(javaSrc).find(),
                "RULE-DB-07 addendum: runtime code must not use session SET/LISTEN/NOTIFY/advisory lock");
    }

    @Test
    void ruleSec10AuditAndExistingV4BlockersAreClosed() throws IOException {
        Path root = resolveRepoRoot();
        String migrations = concatMatching(root.resolve("mediator-layer/src/main/resources/db/migration"), ".sql");
        String javaSrc = concatMatching(root.resolve("mediator-layer/src/main/java"), ".java");
        String lower = (migrations + "\n" + javaSrc).toLowerCase(Locale.ROOT);

        assertTrue(lower.contains("pgaudit")
                        || lower.contains("entitylisteners")
                        || lower.contains("prepersist"),
                "RULE-SEC-10: pgAudit extension or JPA ORM compliance audit hook required");

        String appYml = readIfPresent(root.resolve("mediator-layer/src/main/resources/application.yml"));
        assertTrue(appYml.contains("open-in-view: false"),
                "RULE-DB-05: mediator-layer/src/main/resources/application.yml must set open-in-view: false");
        assertTrue(appYml.contains("ddl-auto: validate"),
                "RULE-DB-09: mediator-layer/src/main/resources/application.yml must set ddl-auto: validate");

        String entitySrc = readIfPresent(root.resolve(
                "mediator-layer/src/main/java/com/xbank/opf/mediator/infrastructure/adapter/out/persistence/"
                        + "PaymentCommandJpaEntity.java"));
        assertTrue(entitySrc.contains("@Version"),
                "RULE-DB-09: PaymentCommandJpaEntity must carry @Version optimistic lock");

        String ocpStorage = readIfPresent(root.resolve("infrastructure/openshift/02-storage-ai.yaml"));
        assertTrue(ocpStorage.contains("@sha256:") && ocpStorage.contains("runAsNonRoot"),
                "RULE-K8S-01: infrastructure/openshift/02-storage-ai.yaml must pin @sha256: digest and runAsNonRoot");
    }

    private static Path resolveRepoRoot() {
        Path cwd = Path.of("").toAbsolutePath();
        if (Files.isDirectory(cwd.resolve("mediator-layer"))) {
            return cwd;
        }
        Path parent = cwd.getParent();
        if (parent != null && Files.isDirectory(parent.resolve("mediator-layer"))) {
            return parent;
        }
        return cwd;
    }

    private static String readIfPresent(Path path) throws IOException {
        return Files.isRegularFile(path) ? Files.readString(path, StandardCharsets.UTF_8) : "";
    }

    private static String concatMatching(Path dir, String suffix) throws IOException {
        if (!Files.isDirectory(dir)) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        try (Stream<Path> walk = Files.walk(dir)) {
            List<Path> paths = walk.filter(Files::isRegularFile)
                    .filter(p -> p.getFileName().toString().endsWith(suffix))
                    .sorted()
                    .toList();
            for (Path p : paths) {
                sb.append(Files.readString(p, StandardCharsets.UTF_8)).append('\n');
            }
        }
        return sb.toString();
    }
}
