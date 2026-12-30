"""Contract tests for .github/workflows/architect-approval.yml and docs/architect-approval-on-head.md."""

from __future__ import annotations

import pathlib
import re
import unittest

ROOT = pathlib.Path(__file__).resolve().parent.parent
WORKFLOW_PATH = ROOT / ".github" / "workflows" / "architect-approval.yml"
DOC_PATH = ROOT / "docs" / "architect-approval-on-head.md"

EXPECTED_RUNNER_EXPR = "${{ github.event.repository.private && 'copur-free' || 'ubuntu-latest' }}"
PINNED_USES_RE = re.compile(
    r"^\s*uses:\s*COPUR/fintechbankx-platform-delivery-iac-cicd-templates/"
    r"\.github/workflows/architect-approval-on-head\.yml@([0-9a-f]{40})\s*$",
    re.MULTILINE,
)
TEMPLATES_REF_RE = re.compile(r"^\s*templates-ref:\s*([0-9a-f]{40})\s*$", re.MULTILINE)


class ArchitectApprovalWorkflowTest(unittest.TestCase):
    def test_workflow_pins_reusable_sha_and_uses_visibility_free_runner(self) -> None:
        self.assertTrue(WORKFLOW_PATH.is_file(), f"Missing {WORKFLOW_PATH}")
        text = WORKFLOW_PATH.read_text(encoding="utf-8")

        uses_match = PINNED_USES_RE.search(text)
        ref_match = TEMPLATES_REF_RE.search(text)
        self.assertIsNotNone(uses_match, "Reusable workflow must be pinned to a 40-char commit SHA")
        self.assertIsNotNone(ref_match, "templates-ref must be pinned to a 40-char commit SHA")
        self.assertEqual(uses_match.group(1), ref_match.group(1), "uses SHA and templates-ref SHA must match")

        self.assertIn(f"runner: {EXPECTED_RUNNER_EXPR}", text)
        self.assertNotIn('runner: ""', text)

        for required in (
            "pull_request:",
            "pull_request_review:",
            "issue_comment:",
            "branches: [master]",
            "contents: read",
            "pull-requests: read",
            "issues: read",
            "statuses: write",
            "cancel-in-progress: false",
        ):
            self.assertIn(required, text, f"Missing required workflow directive: {required}")

    def test_doc_exists_explains_verdicts_and_enforces_anonymity(self) -> None:
        self.assertTrue(DOC_PATH.is_file(), f"Missing {DOC_PATH}")
        doc = DOC_PATH.read_text(encoding="utf-8")
        wf = WORKFLOW_PATH.read_text(encoding="utf-8")

        for token in ("architect-approval-on-head", "VERDICT:", "cicd-devsecops", "ubuntu-latest", "copur-free"):
            self.assertIn(token, doc)

        for content in (doc, wf):
            self.assertIsNone(re.search(r"\bAli\b", content))
            for forbidden in ("Dubai", "Istanbul", "grok-handover"):
                self.assertNotIn(forbidden, content)


if __name__ == "__main__":
    unittest.main()
