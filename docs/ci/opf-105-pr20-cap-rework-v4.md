# OPF-105: Cap-Reached Rework for PR #20 (`zod` 4.6.7)

- **Card**: `OPF-105`
- **Pull Request**: `#20` (`dependabot/npm_and_yarn/presentation-layer/internal-hitl-dashboard/zod-4.6.7`)
- **Base Branch**: `master` (`7f91e30`)
- **Requested By**: `owner`

## Scope of Rework

1. **Rebase onto `origin/master` (`7f91e30`)**
   - Rebased the `zod` `4.4.3 -> 4.6.7` lockfile update in `presentation-layer/internal-hitl-dashboard/package-lock.json` cleanly onto current `master` (incorporating `OPF-78` `minimatch@11.0.13`, `OPF-59` Spring Boot `4.2.1`, `OPF-79` feature adoption, and `OPF-80` Gherkin/Cucumber/MVP-3 manifest enforcement).
2. **Fix Spring Boot `4.2.1` Properties Migrator Bind Failure**
   - Updated `spring.properties.migrator.fail` from invalid enum literal `error` to Spring Boot `4.2.1`'s valid `on-error` (`PropertiesMigrationListener.Fail.ON_ERROR`) across all 5 service `application.yml` files, `scripts/validate_sb42_feature_adoption.py`, `opf/24_spring_boot_4_2_feature_adoption.feature`, and `docs/ci/spring-boot-4-2-diff-and-adoption-report-v4.md`.
3. **Free Self-Hosted CI Hardening (`copur-free`)**
   - Migrated `.github/workflows/change-evidence.yml` and `.github/workflows/opf-devsecops-v4.yml` from `ubuntu-latest` to `[self-hosted, linux, copur-free]` so PR checks execute on the free self-hosted runner without hosted-runner billing failures.
   - Added Maven `3.9.9` bootstrap fallback in `java-tdd`, `actions/setup-java` (Temurin Java 25, SHA-pinned) in `architecture-and-docs` for PlantUML rendering, and `GITLEAKS_ENABLE_UPLOAD_ARTIFACT: false` in `security-and-iac` while preserving all scan gates unchanged.
   - Extended `scripts/validate_ci_build_hardening.py` and `scripts/test_validate_ci_build_hardening.py` to validate bracketed `[self-hosted, linux, copur-free]` runner lists while still rejecting paid runners.
4. **Lockfile & Governance Regression Coverage**
   - Synced `zod@4.6.7` in `presentation-layer/developer-portal/package-lock.json` alongside `presentation-layer/internal-hitl-dashboard/package-lock.json` to clear HIGH-severity advisory `GHSA-mrhx-c7xc-m3w5` across both portals for Trivy.
   - Added `test_portal_zod_entries_are_patched` in `scripts/test_portal_lockfile_sync.py` enforcing `zod >= 4.6.7` in both portal lockfiles.
   - Cleaned stale `/tmp/gitleaks.tmp` on the persistent `copur-free` runner before `gitleaks-action`, persisted Trivy DB cache outside the checkout (`/tmp/copur-trivy-cache`) with `20m` timeout and multi-registry mirror fallback (`ghcr.io`/`public.ecr.aws`/`mirror.gcr.io`), and enabled workflow concurrency cancellation.
5. **Transitive Maven CVE Remediation (Trivy `CRITICAL,HIGH` = 0)**
   - Managed transitive versions in `ai-patterns/pom.xml`, `cognitive-layer/pom.xml`, and `mediator-layer/pom.xml` to latest patched releases: `at.yawk.lz4:lz4-java:1.17.1` (`CVE-2026-106451`), `com.google.guava:guava:33.8.0-jre` (`CVE-2026-102554`), and `org.xerial.snappy:snappy-java:1.1.10.13` (`CVE-2026-108106`, `CVE-2026-93451`, `CVE-2026-93452`).

## Verification Summary

- All 6 Java Maven modules (`mvn -B clean verify`) verified green on Java 25 LTS with JaCoCo >= 85% per module and bundle and 0 deleted/skipped tests.
- All 4 Node/TypeScript workspaces (`frontend-x-bank-souq`, `opf-nebras-mcp-server`, `presentation-layer/developer-portal`, `presentation-layer/internal-hitl-dashboard`) verified green with coverage >= 85%.
- All Python governance unit tests, coverage gates (>= 85%), cumulative `MVP-3.manifest` enforcement, `OpfGherkinAcceptanceLockedTest`, `verify_change_evidence.py`, and `gitleaks` verified clean.
