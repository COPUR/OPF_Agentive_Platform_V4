# OPF-119 (PR #96): Developer Portal `semver` 7.8.6 / 6.3.2 Security Update & Cap-Rework

## Scope
Cap-reached rework for PR #96 (`dependabot/npm_and_yarn/presentation-layer/developer-portal/semver-7.8.6`), synced with `origin/master` (0 commits behind), updating `semver` entries in `presentation-layer/developer-portal/package-lock.json` (`7.8.5 -> 7.8.6` and `6.3.1 -> 6.3.2`) for range-parsing performance and comparator normalization fixes.

## Remediations Applied
- **Lockfile Regression Guard**: Added `test_developer_portal_semver_lock_entries_are_patched` in `scripts/test_portal_lockfile_sync.py` enforcing every `semver` v7 lock entry `>= 7.8.6` and every v6 lock entry `>= 6.3.2` in `presentation-layer/developer-portal/package-lock.json`.
- **Master Sync & Shared CI Stability**: Synced with `origin/master` and applied visibility-based free CI runner selection (`ubuntu-latest` while public; `["self-hosted","linux","copur-free"]` if private), SHA-pinned workflow hardening (`validate_ci_build_hardening.py` `95.96%`), Spring Boot 4.2.1 migrator/BDD step definitions and `validate_sb42_feature_adoption.py` (`98.53%`), gitleaks runner cleanup, Trivy DB mirror cache, and patched Java transitive pins (`lz4-java 1.17.1`, `guava 33.8.0-jre`, `snappy-java 1.1.10.13`).
- **OPF-119 Gate B Traceability & Coverage**: Updated PR #96 description with strict anonymity (`owner`/roles only), card/use-case/feature/Gherkin traceability, measured coverage evidence (`>= 85%` across all Java modules, Node/MCP workspaces, and Python validator scripts), `MVP-3.manifest` (`junit=76`, `node=11`, 0 skips), and independent architect review prompt.
