# OPF-110: Cap-Reached Rework for PR #34 (`@hono/node-server` 2.1.13)

- **Card**: `OPF-110`
- **TaskId**: `pyjh3wulddk5h7m5eukti3gu`
- **Pull Request**: `#34` (`dependabot/npm_and_yarn/opf-nebras-mcp-server/hono/node-server-2.1.11`)
- **Base Branch**: `master` (`7f91e30`)
- **Requested By**: `owner`

## Scope of Rework

1. **Up-to-date with `origin/master` (`7f91e30`)**
   - Integrated all commits from `origin/master` (`OPF-78` `minimatch@11.0.13`, `OPF-59` Spring Boot `4.2.1`, `OPF-79` feature adoption, and `OPF-80` Gherkin/Cucumber/MVP-3 manifest enforcement) into PR #34 without force-push (`0` commits behind `origin/master`), preserving PR #34's `@hono/node-server` `1.19.14 -> 2.1.13` upgrade in `opf-nebras-mcp-server/package-lock.json`.
2. **Fix Spring Boot `4.2.1` Properties Migrator & Locked Gherkin Gate**
   - Updated `spring.properties.migrator.fail` from invalid enum literal `error` to Spring Boot `4.2.1`'s valid `on-error` across all 5 service `application.yml` files, `scripts/validate_sb42_feature_adoption.py`, `opf/24_spring_boot_4_2_feature_adoption.feature`, and `docs/ci/spring-boot-4-2-diff-and-adoption-report-v4.md`.
   - Added `When` steps to `opf/24_spring_boot_4_2_feature_adoption.feature` and executable step definitions in `SpringBoot42FeatureAdoptionStepDefinitions.java` so `OpfGherkinAcceptanceLockedTest.java` (untouched) passes.
3. **Free Self-Hosted CI Hardening (`[self-hosted, linux, copur-free]`)**
   - Migrated `.github/workflows/change-evidence.yml` and `.github/workflows/opf-devsecops-v4.yml` from `ubuntu-latest` to `[self-hosted, linux, copur-free]` with Maven `3.9.9` bootstrap fallback, `actions/cache` `lookup-only` on PR branches (avoiding 36+ min redundant `~/.m2/repository` re-uploads on the persistent self-hosted runner while preserving `master` cache writes), SHA-pinned Temurin Java 25 setup for PlantUML rendering, stale `/tmp/gitleaks.tmp` cleanup + `GITLEAKS_ENABLE_UPLOAD_ARTIFACT: false`, persistent Trivy DB cache (`/tmp/copur-trivy-cache`) with `20m` timeout and multi-registry mirror fallback (`ghcr.io`/`public.ecr.aws`/`mirror.gcr.io`), and workflow concurrency cancellation.
   - Extended `scripts/validate_ci_build_hardening.py` and `scripts/test_validate_ci_build_hardening.py` (`95.96%` coverage) to validate bracketed `[self-hosted, linux, copur-free]` runner lists while still rejecting paid runners.
4. **Security & Lockfile Remediation (Trivy `CRITICAL,HIGH` = 0)**
   - Enforced `@hono/node-server >= 2.1.13` in `opf-nebras-mcp-server` and `zod >= 4.6.7` (`GHSA-mrhx-c7xc-m3w5`) across both portal lockfiles in `scripts/test_portal_lockfile_sync.py`.
   - Managed transitive Maven versions in `ai-patterns/pom.xml`, `cognitive-layer/pom.xml`, and `mediator-layer/pom.xml` to latest patched releases: `at.yawk.lz4:lz4-java:1.17.1` (`CVE-2026-106451`), `com.google.guava:guava:33.8.0-jre` (`CVE-2026-102554`), and `org.xerial.snappy:snappy-java:1.1.10.13` (`CVE-2026-108106`, `CVE-2026-93451`, `CVE-2026-93452`).

## Verification Summary

- `opf-nebras-mcp-server` (`@hono/node-server@2.1.13`): `npm ci`, `npm run build`, `npm run test:coverage` (`11/11` PASS, `99.08%` line coverage), `npm audit --audit-level=high` (`0` HIGH/CRITICAL).
- All 6 Java Maven modules verified green on Java 25 LTS (`382/382` tests, `0` failed, `0` skipped; JaCoCo bundle `91.34%` INSTR / `91.69%` LINE, min module `86.89%` INSTR / `90.84%` LINE) and cumulative MVP-3 `118/118` PASS.
- All 61 Python governance unit tests, Python coverage gates (`>= 85%`), all 15 governance validators, `verify_change_evidence.py`, and `gitleaks` verified clean.
