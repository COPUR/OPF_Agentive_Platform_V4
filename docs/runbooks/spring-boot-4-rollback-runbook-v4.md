# OPF-18.14: Spring Boot 4.1.3 & Java 25 LTS Rollback Runbook

## 1. Pre-Upgrade Baseline & Immutable Rollback Anchor
- **Pre-Spring-Boot-4 Tag:** `pre-sb4`
- **Pre-Spring-Boot-4 Commit (`master` before `PR #56`):** `2a487587187d3631e9f5c8690b33fbdcab4ee510` (`feat(opf-22): enforce inter-module dependency boundaries and ratchet-lock hexagonal leaks in CI (#60)`)
- **First Spring Boot 4 Merge Commit (`PR #56`):** `cca66cf3e97abf040e61af79085b5e5e69faecbb`

| Milestone / Card | PR | Merge SHA | Summary |
|---|---|---|---|
| `OPF-18` (Initial Boot 4 PR) | `#56` | `cca66cf3` | Initial Spring Boot `4.1.2` / Spring Framework `7.0.x` upgrade across 6 modules |
| `OPF-57` / `OPF-18.9` | `#62` | `b20f2880` | Java 25 LTS (`--release 25`, `temurin` 25) alignment + `validate_java_lts_boot4.py` |
| `OPF-51` / `OPF-18.3` | `#63` | `f2f3c8ff` | Unified Jackson 3 (`tools.jackson.databind`, `JacksonException` catch narrowing) |
| `OPF-50` / `OPF-18.2` | `#64` | `63abbb7e` | Boot 4 / Java EE source-idiom guard (`FORBIDDEN_SOURCE_IDIOMS`) & OpenRewrite report |
| `OPF-52` / `OPF-18.4` | `#65` | `c108f437` | Modular Boot 4 starters (`spring-boot-starter-webmvc*`, `FORBIDDEN_CLASSIC_STARTERS`) |
| `OPF-53` / `OPF-18.5` | `#66` | `7c7cae55` | Spring Security 7 MockMvc auth/RBAC/mTLS matrix (`>=90%` security coverage gate) |
| `OPF-54` / `OPF-18.6` | `#67` | `926e52a` | Hibernate 7 JPA PostgreSQL adapters & Testcontainers schema integration test |
| `OPF-55` / `OPF-18.7` | `#68` | `eaab986` | Spring Kafka 4 `@RetryableTopic` + `@BackOff` + `.dlt` `@EmbeddedKafka` integration test |
| `OPF-56` / `OPF-18.8` | `#69` | `806a206` | `spring-boot-properties-migrator` + single `@Validated @ConfigurationProperties` per module |
| `OPF-58` / `OPF-18.10` | `#70` | `9a8d09e` | Spring Boot `4.1.2 -> 4.1.3` & dependency refresh (`Framework 7.0.11`, `Jackson 3.1.8`, `JaCoCo 0.8.16`) |
| `OPF-60` / `OPF-18.12` | `#71` | `54d19ac0` | SHA-pinned GitHub Actions, `~/.m2/repository` cache, `maven-enforcer-plugin` `[25,)` & banned deps |

## 2. Rollback Triggers
Invoke this runbook (via Jira/HITL incident authorization) if a post-merge regression is observed in production or staging release verification that cannot be mitigated forward within SLA:
1. Unrecoverable Spring Boot `4.1.3` / Spring Framework `7.0.11` / Hibernate `7.4.15.Final` / Spring Kafka `4.1.3` runtime failure affecting regulated OAuth2/FAPI2, consent persistence, or payment outbox processing.
2. Classloader, serialization (`tools.jackson.databind`), or security filter-chain defect blocking P0 Open Finance endpoints after deployment.

## 3. Ordered Revert Procedure (Zero Force-Push)
Never force-push `master`. Always revert via an audited rollback PR:

1. **Inspect exact delta from `pre-sb4`:**
   ```bash
   git fetch origin --tags
   git diff pre-sb4..origin/master -- pom.xml '*/pom.xml' .github/workflows/opf-devsecops-v4.yml
   ```
2. **Create a rollback branch from `origin/master`:**
   ```bash
   git checkout -b revert/opf-sb4-rollback origin/master
   ```
3. **Apply clean reverts in reverse merge order (`#71` -> `#56`):**
   ```bash
   git revert --no-commit 54d19ac0 9a8d09e 806a206 eaab986 926e52a 7c7cae55 c108f437 63abbb7e f2f3c8ff b20f2880 cca66cf3
   ```
   Resolve any documentation/additive non-runtime deltas carefully so unrelated post-`#56` security/resilience fixes (`#57`–`#61` except `#56`/`#62`+) remain intact, and downgrade module `pom.xml` files + `maven-enforcer-plugin` rules back to the `pre-sb4` (`2a487587`) baseline cleanly.
4. **Update CI validators synchronously inside the same rollback PR:**
   - Adjust `scripts/validate_java_lts_boot4.py`, `scripts/validate_ci_build_hardening.py`, and `.github/workflows/opf-devsecops-v4.yml` so the rollback PR passes gate-file review cleanly without weakening unrelated coverage or security gates.
5. **Post-Rollback Verification:**
   ```bash
   mvn verify -B -ntp
   python3 -m unittest discover -s scripts -p 'test_*.py'
   python3 scripts/verify_change_evidence.py --base-ref origin/master --head-ref HEAD
   gitleaks detect --source . --no-git
   ```
6. Obtain DevSecOps (`cicd-devsecops`), Application Architect, and Technology Architect `APPROVE` verdicts on the rollback PR head SHA before Engineering Lead merge.
