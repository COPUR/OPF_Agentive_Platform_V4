import pathlib
import sys
import tempfile
import unittest

sys.path.insert(0, str(pathlib.Path(__file__).resolve().parent))
import validate_ci_build_hardening

GOOD_POM = """<project>
  <build><plugins><plugin>
    <groupId>org.apache.maven.plugins</groupId>
    <artifactId>maven-enforcer-plugin</artifactId>
    <executions><execution><id>enforce</id><goals><goal>enforce</goal></goals>
      <configuration><rules>
        <requireJavaVersion><version>[25,)</version></requireJavaVersion>
        <bannedDependencies><excludes>
          <exclude>javax.servlet:*</exclude>
          <exclude>javax.persistence:*</exclude>
          <exclude>javax.validation:*</exclude>
          <exclude>org.springframework.retry:*</exclude>
          <exclude>org.springframework.boot:spring-boot-starter-web</exclude>
        </excludes></bannedDependencies>
      </rules></configuration>
    </execution></executions>
  </plugin></plugins></build>
</project>
"""

GOOD_WORKFLOW = """name: CI
jobs:
  java-tdd:
    runs-on: ubuntu-latest
    steps:
      - uses: actions/checkout@11d5960a326750d5838078e36cf38b85af677262 # v4.4.0
      - uses: actions/cache@0057852bfaa89a56745cba8c7296529d2fc39830 # v4.3.0
        with:
          path: ~/.m2/repository
          key: maven-${{ runner.os }}-${{ hashFiles('**/pom.xml') }}
          restore-keys: |
            maven-${{ runner.os }}-
"""


class ValidateCiBuildHardeningTest(unittest.TestCase):
    def test_validates_repo_workflows_sha_pinning_cache_and_enforcer(self):
        repo_root = pathlib.Path(__file__).resolve().parent.parent
        res = validate_ci_build_hardening.validate_repo(repo_root)
        self.assertTrue(res.valid, msg="\n".join(res.errors))
        self.assertGreaterEqual(res.workflows_checked, 2)
        self.assertGreaterEqual(res.actions_checked, 9)
        self.assertEqual(res.poms_checked, 6)
        self.assertEqual(validate_ci_build_hardening.main(["--repo-root", str(repo_root)]), 0)

    def test_fails_closed_on_unpinned_action_paid_runner_missing_cache_or_missing_enforcer(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = pathlib.Path(tmp)
            wf_dir = root / ".github" / "workflows"
            wf_dir.mkdir(parents=True)
            (wf_dir / "opf-devsecops-v4.yml").write_text(GOOD_WORKFLOW, encoding="utf-8")
            for mod in validate_ci_build_hardening.ALL_JAVA_MODULES:
                pom = root / mod / "pom.xml"
                pom.parent.mkdir(parents=True, exist_ok=True)
                pom.write_text(GOOD_POM, encoding="utf-8")

            ok = validate_ci_build_hardening.validate_repo(root)
            self.assertTrue(ok.valid, msg="\n".join(ok.errors))

            # Break workflow + 3 POM invariants
            (wf_dir / "opf-devsecops-v4.yml").write_text(
                "jobs:\n  bad:\n    runs-on: macos-15-large\n    steps:\n      - uses: actions/checkout@v4\n",
                encoding="utf-8",
            )
            (root / "ai-patterns" / "pom.xml").write_text("<project/>", encoding="utf-8")
            (root / "cognitive-layer" / "pom.xml").write_text(
                "<project><build><plugins><plugin><artifactId>maven-enforcer-plugin</artifactId></plugin></plugins></build></project>",
                encoding="utf-8",
            )
            (root / "mediator-layer" / "pom.xml").write_text("<project><broken", encoding="utf-8")

            bad = validate_ci_build_hardening.validate_repo(root)
            self.assertFalse(bad.valid)
            self.assertEqual(validate_ci_build_hardening.main(["--repo-root", str(root)]), 1)
            joined = "\n".join(bad.errors)
            self.assertIn("pinned to 40-char commit SHA", joined)
            self.assertIn("not in free-only allowlist", joined)
            self.assertIn("actions/cache for ~/.m2/repository", joined)
            self.assertIn("missing maven-enforcer-plugin", joined)
            self.assertIn("requireJavaVersion must enforce [25,)", joined)
            self.assertIn("invalid XML", joined)

            # Missing workflow dir + missing pom
            with tempfile.TemporaryDirectory() as empty_dir:
                empty_res = validate_ci_build_hardening.validate_repo(pathlib.Path(empty_dir))
                self.assertFalse(empty_res.valid)
                self.assertIn("missing workflows directory", "\n".join(empty_res.errors))
                self.assertIn("missing pom.xml", "\n".join(empty_res.errors))

    def test_accepts_bracketed_copur_free_runner_and_rejects_paid_label_list(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = pathlib.Path(tmp)
            wf_dir = root / ".github" / "workflows"
            wf_dir.mkdir(parents=True)
            (wf_dir / "opf-devsecops-v4.yml").write_text(
                "jobs:\n  java-tdd:\n    runs-on: [self-hosted, linux, copur-free]\n    steps:\n"
                "      - uses: actions/cache@0057852bfaa89a56745cba8c7296529d2fc39830\n"
                "        with:\n          path: ~/.m2/repository\n          restore-keys: |\n            m2-\n",
                encoding="utf-8",
            )
            ok_errors: list[str] = []
            validate_ci_build_hardening._validate_workflows(root, ok_errors)
            self.assertEqual(ok_errors, [])

            (wf_dir / "opf-devsecops-v4.yml").write_text(
                "jobs:\n  java-tdd:\n    runs-on: [self-hosted, macos-15-large]\n    steps:\n"
                "      - uses: actions/cache@0057852bfaa89a56745cba8c7296529d2fc39830\n"
                "        with:\n          path: ~/.m2/repository\n          restore-keys: |\n            m2-\n",
                encoding="utf-8",
            )
            bad_errors: list[str] = []
            validate_ci_build_hardening._validate_workflows(root, bad_errors)
            self.assertTrue(any("not in free-only allowlist" in e for e in bad_errors))

            (wf_dir / "opf-devsecops-v4.yml").write_text(
                "jobs:\n  java-tdd:\n"
                "    runs-on: ${{ github.event.repository.private && fromJSON('[\"self-hosted\",\"linux\",\"copur-free\"]') || 'ubuntu-latest' }}\n"
                "    steps:\n"
                "      - uses: actions/cache@0057852bfaa89a56745cba8c7296529d2fc39830\n"
                "        with:\n          path: ~/.m2/repository\n          restore-keys: |\n            m2-\n",
                encoding="utf-8",
            )
            vis_errors: list[str] = []
            validate_ci_build_hardening._validate_workflows(root, vis_errors)
            self.assertEqual(vis_errors, [])

            (wf_dir / "architect-approval.yml").write_text(
                "jobs:\n  architect-approval:\n"
                "    uses: COPUR/fintechbankx-platform-delivery-iac-cicd-templates/.github/workflows/architect-approval-on-head.yml@abb09d99481307aba2efb71a192bd7e10cb10955\n",
                encoding="utf-8",
            )
            reusable_ok: list[str] = []
            validate_ci_build_hardening._validate_workflows(root, reusable_ok)
            self.assertEqual(reusable_ok, [])

            (wf_dir / "architect-approval.yml").write_text(
                "jobs:\n  architect-approval:\n"
                "    uses: COPUR/fintechbankx-platform-delivery-iac-cicd-templates/.github/workflows/architect-approval-on-head.yml@main\n",
                encoding="utf-8",
            )
            reusable_bad: list[str] = []
            validate_ci_build_hardening._validate_workflows(root, reusable_bad)
            self.assertTrue(any("pinned to 40-char commit SHA" in e for e in reusable_bad))


if __name__ == "__main__":
    unittest.main()
