# OpenRewrite Spring Boot 4 (`UpgradeSpringBoot_4_0`) Dry-Run Audit Report

- **Card / Task**: `OPF-50` (`OPF-18.2`, parent `OPF-18`)
- **Base Commit**: `f2f3c8ff6c8f37e40f27069c4e280a8341609311` (`origin/master`)
- **Execution Mode**: Read-only `org.openrewrite.maven:rewrite-maven-plugin:dryRun` with `org.openrewrite.recipe:rewrite-spring:6.37.1` (`org.openrewrite.java.spring.boot4.UpgradeSpringBoot_4_0`) executed on a temporary throwaway branch/worktree (`throwaway/openrewrite-dryrun`), deleted immediately after log collection. **Zero OpenRewrite patches were auto-applied** to `master` or feature branches.
- **Java Runtime**: OpenJDK `25.0.4.1` (`--release 25`, classfile major `69`)

## Per-Module Dry-Run Summary

| Module | `dryRun` Status | Candidate Files Flagged | Primary Hand-Picked Follow-Up Actions Mapped to `OPF-18.n` |
| --- | --- | --- | --- |
| `opf-nebras-java-sdk` | `BUILD SUCCESS` | `1` (`pom.xml`) | Align JUnit/plugin coordinates & `maven-enforcer` in `OPF-18.4` / `OPF-18.12`. |
| `anti-corruption-layer` | `BUILD SUCCESS` | `1` (`pom.xml`) | Migrate `spring-boot-starter-web` → `spring-boot-starter-webmvc` (`OPF-18.4`). |
| `cognitive-layer` | `BUILD SUCCESS` | `1` (`pom.xml`) | Migrate `spring-boot-starter-web` → `spring-boot-starter-webmvc` (`OPF-18.4`). |
| `mediator-layer` | `BUILD SUCCESS` | `1` (`pom.xml`) | Migrate `spring-boot-starter-web` → `spring-boot-starter-webmvc` (`OPF-18.4`). |
| `identity-access/party-data-service` | `BUILD SUCCESS` | `5` (`pom.xml`, `application.yml`, `KeycloakClientProvisioningAdapter.java`, `CaapFapi2ExecutableComplianceCiTest.java`, `KeycloakAdminApiIntegrationTest.java`) | Migrate `spring-boot-starter-web` → `spring-boot-starter-webmvc` and `spring-boot-starter-oauth2-resource-server` → `spring-boot-starter-security-oauth2-resource-server` (`OPF-18.4`); verify properties & auth matrix (`OPF-18.5`, `OPF-18.8`). |
| `ai-patterns` | `BUILD SUCCESS` | `12` (`pom.xml`, `application.yml`, `ScrumCeremoniesActivitiesImpl.java`, `WebClientConfluenceEvidenceAdapter.java`, `WebClientSlackNotificationAdapter.java`, `WebClientJiraHitlLedgerAdapter.java`, `PgVectorSemanticCacheStore.java`, `FteScrumControllerAndWebSocketConfigTest.java`, `WebClientGithubAdapterTest.java`, `WebClientJiraAdapterTest.java`, `JiraSlackConfluenceAdaptersTest.java`, `KafkaAndTemporalResilienceTest.java`) | Modularize `spring-boot-starter-web` → `spring-boot-starter-webmvc` & remove redundant managed versions (`OPF-18.4`); run `spring-boot-properties-migrator` & consolidate properties (`OPF-18.8`). |

## Legacy Boot-3 / Java-EE Source-Idiom CI Guard

[`scripts/validate_java_lts_boot4.py`](../../scripts/validate_java_lts_boot4.py) (`FORBIDDEN_SOURCE_IDIOMS`, tested in [`scripts/test_validate_java_lts_boot4.py`](../../scripts/test_validate_java_lts_boot4.py)) fails CI immediately (`exit 1`) on any occurrence across all 6 modules (`src/main` and `src/test`) of:

- `org.springframework.retry` (prevents recurrence of the `05:13` `@Backoff` merge regression in `AgentIngestionKafkaListener`)
- `javax.servlet`, `javax.persistence`, `javax.validation`
- `com.fasterxml.jackson.databind` (`com.fasterxml.jackson.annotation` allowed)
- `@MockBean`, `@SpyBean`
- `WebSecurityConfigurerAdapter`

## Modular Starter Guard & `OPF-18.4` Completion (`OPF-52`)

`FORBIDDEN_CLASSIC_STARTERS` in [`scripts/validate_java_lts_boot4.py`](../../scripts/validate_java_lts_boot4.py) additionally rejects classic Boot-3 POM starters (`spring-boot-starter-web`, `spring-boot-starter-oauth2-resource-server`, `spring-boot-starter-oauth2-client`, `spring-boot-starter-oauth2-authorization-server`, `spring-boot-starter-aop`) after migrating all 5 Spring Boot modules (`ai-patterns`, `cognitive-layer`, `mediator-layer`, `anti-corruption-layer`, `identity-access/party-data-service`) to Boot 4 modular starters (`spring-boot-starter-webmvc`, `spring-boot-starter-security-oauth2-resource-server`, `spring-boot-starter-webmvc-test`).

## Spring Boot `4.2.1` Upgrade Dry-Run Audit (`OPF-59` / `OPF-18.11`)

- **Card / Task**: `OPF-59` (`OPF-18.11`, parent `OPF-18`)
- **Target Version**: Spring Boot `4.2.1` (post-`4.2.1` GA) on Java 25 LTS (`--release 25`, classfile major `69`, `547` classfiles verified)
- **Execution Mode**: Read-only `org.openrewrite.maven:rewrite-maven-plugin:6.46.1:dryRun` with `org.openrewrite.recipe:rewrite-spring:6.37.1` (`org.openrewrite.java.spring.boot4.UpgradeSpringBoot_4_0`). **Zero patches auto-applied.**
- **4.2.x Release-Notes Audit**: Zero usages of deprecated `RestTemplate` / `TestRestTemplate`, `spring-boot-starter-pulsar`, or `spring-boot-starter-amqp` across all 6 modules.
- **Verification**: All 6 modules pass `mvn -B clean verify` on Spring Boot `4.2.1` with auth+RBAC matrix (`OPF-18.5`), JPA Testcontainers (`OPF-18.6`), and Kafka retry/DLT (`OPF-18.7`) suites unchanged and green. Minimum version guard in [`scripts/validate_java_lts_boot4.py`](../../scripts/validate_java_lts_boot4.py) bumped to `MIN_SPRING_BOOT_VERSION = (4, 2, 1)`.
