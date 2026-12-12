import pathlib
import sys
import tempfile
import unittest

sys.path.insert(0, str(pathlib.Path(__file__).resolve().parent))
import validate_threat_model


class ValidateThreatModelTest(unittest.TestCase):
    def test_validates_stride_threat_model_and_all_maven_jacoco_gates(self):
        repo_root = pathlib.Path(__file__).resolve().parent.parent
        res = validate_threat_model.validate_repo(repo_root)
        self.assertTrue(res.valid, msg=str(res.errors))
        self.assertGreaterEqual(res.module_count, 6)
        self.assertGreaterEqual(res.stride_category_count, 6)
        self.assertEqual(validate_threat_model.main(["--repo-root", str(repo_root)]), 0)

    def test_fails_closed_when_threat_model_or_jacoco_gate_is_missing_or_weakened(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = pathlib.Path(tmp)
            bad_missing = validate_threat_model.validate_repo(root)
            self.assertFalse(bad_missing.valid)
            self.assertEqual(validate_threat_model.main(["--repo-root", str(root)]), 1)

            (root / "docs/security").mkdir(parents=True)
            (root / "docs/security/stride-threat-model-v4.md").write_text("# Incomplete\n", encoding="utf-8")
            (root / "ai-patterns").mkdir(parents=True)
            (root / "ai-patterns/pom.xml").write_text(
                "<project><properties><coverage.minimum>0.50</coverage.minimum></properties></project>",
                encoding="utf-8",
            )
            bad = validate_threat_model.validate_repo(root)
            self.assertFalse(bad.valid)
            joined = "\n".join(bad.errors)
            self.assertIn("STRIDE category", joined)
            self.assertIn("below minimum 0.86", joined)
            self.assertIn("missing JaCoCo gate", joined)


if __name__ == "__main__":
    unittest.main()
