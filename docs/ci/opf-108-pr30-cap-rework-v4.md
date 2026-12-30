# OPF-108: Cap-Reached Rework for PR #30 (`zod` 4.6.7)

- **Card**: `OPF-108`
- **TaskId**: `uierivjef16c2vm75wvwg88g`
- **Pull Request**: `#30` (`dependabot/npm_and_yarn/presentation-layer/developer-portal/zod-4.6.7`)
- **Base Branch**: `master` (`7f91e30`)
- **Requested By**: `owner`

## Scope of Rework

1. **Up-to-date with `origin/master` (`7f91e30`)**
   - Integrated all 18 commits from `origin/master` (`OPF-78` `minimatch@11.0.13`, `OPF-59` Spring Boot `4.2.1`, `OPF-79` feature adoption, and `OPF-80` Gherkin/Cucumber/MVP-3 manifest enforcement) into PR #30 without force-push (`0` commits behind `origin/master`).
2. **Fix Spring Boot `4.2.1` Properties Migrator & Locked Gherkin Gate**
   - Updated `spring.properties.migrator.fail` from invalid enum literal `error` to Spring Boot `4.2.1`'s valid `on-error` across all 5 service `application.yml` files, `scripts/validate_sb42_feature_adoption.py`, `opf/24_spring_boot_4_2_feature_adoption.feature`, and `docs/ci/spring-boot-4-2-diff-and-adoption-report-v4.md`.
   - Added `When` steps to `opf/24_spring_boot_4_2_feature_adoption.feature` and executable step definitions in `SpringBoot42FeatureAdoptionStepDefinitions.java` so `OpfGherkinAcceptanceLockedTest.java` (untouched) passes.
3. **Free Self-Hosted CI Hardening (`[self-hosted, linux, copur-free]`)**
   - Migrated `.github/workflows/change-evidence.yml` and `.github/workflows/opf-devsecops-v4.yml` from `ubuntu-latest` to `[self-hosted, linux, copur-free]` with Maven `3.9.9` bootstrap fallback, SHA-pinned Temurin Java 25 setup for PlantUML rendering, stale `/tmp/gitleaks.tmp` cleanup + `GITLEAKS_ENABLE_UPLOAD_ARTIFACT: false`, persistent Trivy DB cache (`/tmp/copur-trivy-cache`) with `20m` timeout and multi-registry mirror fallback (`ghcr.io`/`public.ecr.aws`/`mirror.gcr.io`), and workflow concurrency cancellation.
   - Extended `scripts/validate_ci_build_hardening.py` and `scripts/test_validate_ci_build_hardening.py` (`95.96%` coverage) to validate bracketed `[self-hosted, linux, copur-free]` runner lists while still rejecting paid runners.
4. **Cross-Portal `zod@4.6.7` & Transitive Maven CVE Remediation (Trivy `CRITICAL,HIGH` = 0)**
   - Synced `zod@4.6.7` in `presentation-layer/internal-hitl-dashboard/package-lock.json` alongside PR #30's `presentation-layer/developer-portal/package-lock.json` update (clearing HIGH-severity advisory `GHSA-mrhx-c7xc-m3w5` across both portals) and added `test_portal_zod_entries_are_patched` in `scripts/test_portal_lockfile_sync.py` (`97.30%` coverage).
   - Managed transitive Maven versions in `ai-patterns/pom.xml`, `cognitive-layer/pom.xml`, and `mediator-layer/pom.xml` to latest patched releases: `at.yawk.lz4:lz4-java:1.17.1` (`CVE-2026-106451`), `com.google.guava:guava:33.8.0-jre` (`CVE-2026-102554`), and `org.xerial.snappy:snappy-java:1.1.10.13` (`CVE-2026-108106`, `CVE-2026-93451`, `CVE-2026-93452`).

## Verification Summary

- All 6 Java Maven modules (`mvn -B clean verify`) verified green on Java 25 LTS (`382/382` tests, `0` failed, `0` skipped; JaCoCo bundle `91.34%` INSTR / `91.69%` LINE, min module `86.89%` INSTR / `90.84%` LINE).
- Cumulative MVP-3 journeys (`-Dgroups="mvp|mvp2|mvp3"`): `118/118` PASS, `verify_cumulative_manifest.py` PASS (`junit=76`, `node=11`, `MVP-3.manifest`, `LINE=90.84%`).
- All 4 Node/TypeScript workspaces verified green (`52/52` tests, coverage `>= 85%`, `0` HIGH/CRITICAL vulnerabilities).
- All 60 Python governance unit tests, Python coverage gates (`>= 85%`), `verify_change_evidence.py`, and `gitleaks` verified clean.
