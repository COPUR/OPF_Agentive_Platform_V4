import pathlib
import sys
import tempfile
import unittest

sys.path.insert(0, str(pathlib.Path(__file__).resolve().parent))
import validate_sb4_closeout


GOOD_RUNBOOK = """# OPF-18.14 Spring Boot 4 & Java 25 LTS Rollback Runbook

## Baseline Tag & Commit
- Pre-Spring-Boot-4 baseline tag: `pre-sb4` (`2a487587`, commit immediately before PR `#56` `cca66cf3`)

## Ordered Revert Procedure
1. Create a rollback branch from `master` (`git checkout -b revert/opf-sb4-rollback`) — never force-push `master`.
2. Verify baseline delta against `pre-sb4` (`git diff pre-sb4..HEAD -- pom.xml */pom.xml`) and apply `git revert` across Spring Boot `4.1.3` / Java `25` commits in reverse merge order (`#71` -> `#56`) or restore module `pom.xml` versions cleanly.
3. Restore `maven-enforcer-plugin` rules and `validate_java_lts_boot4.py` / workflow assertions cleanly in the rollback PR.
4. Re-run `mvn verify`, Python unittest/coverage gates, and `gitleaks` before opening the rollback PR.
"""

GOOD_TECH_ARCH = """# Technology Architecture
- Microservices Core: Spring Boot `4.1.3` on Java 25 LTS (`--release 25`), close-out complete (`OPF-18.14`) with [Spring Boot 4 Rollback Runbook](runbooks/spring-boot-4-rollback-runbook-v4.md) referencing `pre-sb4` (`2a487587`) and merge SHAs `#56`, `#62`-`#71`.
"""

GOOD_TODO = """# TODO Checklist
- [x] Upgrade Spring Boot `3.2.x` -> `4.1.x` (Spring Framework 7) and align native `--release 25` LTS bytecode (`OPF4-US-014` / `OPF-18`..`OPF-18.14`, rollback runbook [docs/runbooks/spring-boot-4-rollback-runbook-v4.md](docs/runbooks/spring-boot-4-rollback-runbook-v4.md)).
"""


class ValidateSb4CloseoutTest(unittest.TestCase):
    def test_validates_repo_sb4_closeout_artifacts_and_rollback_runbook(self):
        repo_root = pathlib.Path(__file__).resolve().parent.parent
        res = validate_sb4_closeout.validate_repo(repo_root)
        self.assertTrue(res.valid, msg="\n".join(res.errors))
        self.assertGreaterEqual(res.checked_files, 3)
        self.assertEqual(validate_sb4_closeout.main(["--repo-root", str(repo_root)]), 0)

    def test_fails_closed_when_runbook_baseline_or_closeout_docs_missing_or_stale(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = pathlib.Path(tmp)
            (root / "docs" / "runbooks").mkdir(parents=True)
            (root / "docs" / "runbooks" / "spring-boot-4-rollback-runbook-v4.md").write_text(
                GOOD_RUNBOOK, encoding="utf-8"
            )
            (root / "docs" / "technology_architecture_v4.md").write_text(GOOD_TECH_ARCH, encoding="utf-8")
            (root / "TODO.md").write_text(GOOD_TODO, encoding="utf-8")

            ok = validate_sb4_closeout.validate_repo(root)
            self.assertTrue(ok.valid, msg="\n".join(ok.errors))

            # Remove pre-sb4 baseline tag reference and revert steps
            (root / "docs" / "runbooks" / "spring-boot-4-rollback-runbook-v4.md").write_text(
                "# Empty runbook\n", encoding="utf-8"
            )
            (root / "docs" / "technology_architecture_v4.md").write_text(
                "# Tech Arch\n--release 26 stale target.\n", encoding="utf-8"
            )
            (root / "TODO.md").write_text(
                "- [ ] Upgrade Spring Boot 3.2.x -> 4.1.x (`OPF4-US-014`)\n", encoding="utf-8"
            )

            bad = validate_sb4_closeout.validate_repo(root)
            self.assertFalse(bad.valid)
            self.assertEqual(validate_sb4_closeout.main(["--repo-root", str(root)]), 1)
            joined = "\n".join(bad.errors)
            self.assertIn("pre-sb4", joined)
            self.assertIn("OPF-18.14", joined)
            self.assertIn("--release 26", joined)
            self.assertIn("OPF4-US-014", joined)

            with tempfile.TemporaryDirectory() as empty_dir:
                empty_res = validate_sb4_closeout.validate_repo(pathlib.Path(empty_dir))
                self.assertFalse(empty_res.valid)
                self.assertIn("missing rollback runbook", "\n".join(empty_res.errors))
                self.assertIn("missing technology architecture doc", "\n".join(empty_res.errors))
                self.assertIn("missing TODO.md", "\n".join(empty_res.errors))


if __name__ == "__main__":
    unittest.main()
