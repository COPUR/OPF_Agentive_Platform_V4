# OPF-121 (PR #98): Visibility-Based Free CI Runner Migration & Cap-Rework

## Scope
Cap-reached rework for PR #98 (`chore/opf-81-self-hosted-runner`), up to date with `origin/master` (0 commits behind), upgrading CI runner selection across `.github/workflows/change-evidence.yml` and `.github/workflows/opf-devsecops-v4.yml` from static self-hosted labels to visibility-based free runner selection:

```yaml
runs-on: ${{ github.event.repository.private && fromJSON('["self-hosted","linux","copur-free"]') || 'ubuntu-latest' }}
```

Public repository runs execute for free on GitHub-hosted `ubuntu-latest`, while private repository runs automatically select the free self-hosted `["self-hosted","linux","copur-free"]` runner.

## Remediations Applied
- **Workflow Runner Hardening**: Updated all 6 jobs across `.github/workflows/change-evidence.yml` (1) and `.github/workflows/opf-devsecops-v4.yml` (5) to visibility-based free runner selection; added Maven fallback installer, Java 25 setup in `architecture-and-docs`, concurrency cancellation, gitleaks runner temp cleanup, and Trivy DB mirror cache configuration.
- **CI Hardening Validator (`scripts/validate_ci_build_hardening.py`)**: Extended the free-only runner allowlist to accept the canonical visibility-based expression and multi-segment SHA-pinned reusable workflows while failing closed on paid runners and unpinned actions (`95.96%` line coverage).
- **Spring Boot 4.2.1 & Security CI Fixes**: Added `SpringBoot42FeatureAdoptionStepDefinitions.java`, anchored `validate_sb42_feature_adoption.py` strategy validation (`98.53%` line coverage), and pinned patched transitive dependencies (`lz4-java 1.17.1`, `guava 33.8.0-jre`, `snappy-java 1.1.10.13`) to clear Trivy HIGH CVEs.
- **Traceability & Gates**: Updated PR #98 description with strict anonymity (`owner`/roles only), card/use-case/feature/Gherkin traceability, measured coverage evidence (`>= 85%`), `MVP-3.manifest` (`junit=76`, `node=11`, 0 skips), and independent architect review prompt.
