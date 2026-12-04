import contextlib
import io
import subprocess
import sys
import unittest
from pathlib import Path
from unittest import mock

sys.path.insert(0, str(Path(__file__).resolve().parent))

from verify_change_evidence import (
    build_report,
    changed_paths_from_git,
    format_report,
    main,
    parse_args,
)


class VerifyChangeEvidenceTest(unittest.TestCase):
    def test_accepts_docs_only_change(self):
        report = build_report(["docs/gap_todo_v4.md"])

        self.assertTrue(report.is_valid)
        self.assertFalse(report.needs_evidence)

    def test_rejects_source_change_without_test_or_docs(self):
        report = build_report([
            "identity-access/party-data-service/src/main/java/com/xbank/opf/party/application/service/TppProvisioningService.java"
        ])

        self.assertFalse(report.is_valid)
        self.assertFalse(report.has_test_evidence)
        self.assertFalse(report.has_documentation_evidence)

    def test_rejects_source_change_without_docs(self):
        report = build_report([
            "identity-access/party-data-service/src/main/java/com/xbank/opf/party/application/service/TppProvisioningService.java",
            "identity-access/party-data-service/src/test/java/com/xbank/opf/party/application/service/TppProvisioningServiceTest.java",
        ])

        self.assertFalse(report.is_valid)
        self.assertTrue(report.has_test_evidence)
        self.assertFalse(report.has_documentation_evidence)

    def test_accepts_source_change_with_test_and_docs(self):
        report = build_report([
            "identity-access/party-data-service/src/main/java/com/xbank/opf/party/application/service/TppProvisioningService.java",
            "identity-access/party-data-service/src/test/java/com/xbank/opf/party/application/service/TppProvisioningServiceTest.java",
            "docs/gap_todo_v4.md",
        ])

        self.assertTrue(report.is_valid)
        self.assertTrue(report.has_test_evidence)
        self.assertTrue(report.has_documentation_evidence)

    def test_ignores_generated_and_dependency_paths(self):
        report = build_report([
            "frontend-x-bank-souq/node_modules/pkg/index.js",
            "cognitive-layer/target/generated/Foo.java",
        ])

        self.assertTrue(report.is_valid)
        self.assertEqual((), report.changed_paths)

    def test_normalizes_windows_paths_and_recognizes_readme_github_and_spec_tests(self):
        report = build_report([
            r"  frontend-x-bank-souq\src\App.tsx  ",
            r"frontend-x-bank-souq\src\App.spec.tsx",
            "README.md",
            ".github/workflows/change-evidence.yml",
            "",
        ])

        self.assertTrue(report.is_valid)
        self.assertEqual(("frontend-x-bank-souq/src/App.tsx",), report.source_paths)
        self.assertEqual(("frontend-x-bank-souq/src/App.spec.tsx",), report.test_paths)
        self.assertEqual(
            (".github/workflows/change-evidence.yml", "README.md"),
            report.documentation_paths,
        )

    def test_format_report_outputs_pass_and_fail_details(self):
        passing = build_report(["docs/gap_todo_v4.md"])
        pass_text = format_report(passing)
        self.assertIn("Change evidence report:", pass_text)
        self.assertIn("Result: PASS", pass_text)

        missing_both = build_report(["ai-patterns/src/main/java/Foo.java"])
        fail_both_text = format_report(missing_both)
        self.assertIn("Result: FAIL", fail_both_text)
        self.assertIn("Missing test evidence for production-source change.", fail_both_text)
        self.assertIn("Missing documentation evidence for production-source change.", fail_both_text)

        missing_docs = build_report([
            "ai-patterns/src/main/java/Foo.java",
            "ai-patterns/src/test/java/FooTest.java",
        ])
        fail_docs_text = format_report(missing_docs)
        self.assertIn("Result: FAIL", fail_docs_text)
        self.assertNotIn("Missing test evidence", fail_docs_text)
        self.assertIn("Missing documentation evidence for production-source change.", fail_docs_text)

    def test_parse_args_defaults_and_overrides(self):
        defaults = parse_args([])
        self.assertEqual([], defaults.paths)
        self.assertEqual("origin/master", defaults.base_ref)
        self.assertEqual("HEAD", defaults.head_ref)

        custom = parse_args(["--base-ref", "HEAD~1", "--head-ref", "feature", "README.md"])
        self.assertEqual(["README.md"], custom.paths)
        self.assertEqual("HEAD~1", custom.base_ref)
        self.assertEqual("feature", custom.head_ref)

    def test_changed_paths_from_git_invokes_git_diff_and_strips_blank_lines(self):
        completed = subprocess.CompletedProcess(
            args=["git", "diff", "--name-only", "origin/master...HEAD"],
            returncode=0,
            stdout="README.md\n\nscripts/verify_change_evidence.py\n   \n",
            stderr="",
        )
        with mock.patch("verify_change_evidence.subprocess.run", return_value=completed) as run_mock:
            paths = changed_paths_from_git("origin/master", "HEAD")

        run_mock.assert_called_once_with(
            ["git", "diff", "--name-only", "origin/master...HEAD"],
            check=True,
            text=True,
            stdout=subprocess.PIPE,
            stderr=subprocess.PIPE,
        )
        self.assertEqual(("README.md", "scripts/verify_change_evidence.py"), paths)

    def test_main_cli_explicit_paths_and_git_diff_mode(self):
        buf = io.StringIO()
        with contextlib.redirect_stdout(buf):
            code_pass = main([
                "ai-patterns/src/main/java/Foo.java",
                "ai-patterns/src/test/java/FooTest.java",
                "docs/gap_todo_v4.md",
            ])
        self.assertEqual(0, code_pass)
        self.assertIn("Result: PASS", buf.getvalue())

        buf = io.StringIO()
        with contextlib.redirect_stdout(buf):
            code_fail = main(["ai-patterns/src/main/java/Foo.java"])
        self.assertEqual(1, code_fail)
        self.assertIn("Result: FAIL", buf.getvalue())

        buf = io.StringIO()
        with mock.patch(
            "verify_change_evidence.changed_paths_from_git",
            return_value=("docs/gap_todo_v4.md",),
        ) as git_mock, contextlib.redirect_stdout(buf):
            code_git = main(["--base-ref", "origin/master", "--head-ref", "HEAD"])
        self.assertEqual(0, code_git)
        git_mock.assert_called_once_with("origin/master", "HEAD")
        self.assertIn("Result: PASS", buf.getvalue())


if __name__ == "__main__":
    unittest.main()
