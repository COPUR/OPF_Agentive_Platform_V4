import pathlib
import sys
import tempfile
import unittest

sys.path.insert(0, str(pathlib.Path(__file__).resolve().parent))
import validate_sb42_feature_adoption


class ValidateSb42FeatureAdoptionTest(unittest.TestCase):
    def test_repo_satisfies_all_sb42_adopted_features_and_13_scenarios(self):
        repo_root = pathlib.Path(__file__).resolve().parent.parent
        res = validate_sb42_feature_adoption.validate_repo(repo_root)
        self.assertTrue(res.valid, msg="\n".join(res.errors))
        self.assertEqual(res.services_checked, 5)
        self.assertEqual(validate_sb42_feature_adoption.main(["--repo-root", str(repo_root)]), 0)

    def test_fails_closed_on_missing_or_legacy_properties(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = pathlib.Path(tmp)
            res = validate_sb42_feature_adoption.validate_repo(root)
            self.assertFalse(res.valid)
            self.assertEqual(validate_sb42_feature_adoption.main(["--repo-root", str(root)]), 1)

    def test_fails_closed_on_missing_tokens_wrong_scenarios_and_legacy_service_config(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = pathlib.Path(tmp)
            report = root / validate_sb42_feature_adoption.REPORT_REL
            report.parent.mkdir(parents=True, exist_ok=True)
            report.write_text("incomplete report\n", encoding="utf-8")

            feature = root / validate_sb42_feature_adoption.FEATURE_REL
            feature.parent.mkdir(parents=True, exist_ok=True)
            feature.write_text("Feature: Incomplete\n  Scenario: Only one\n", encoding="utf-8")

            for svc in validate_sb42_feature_adoption.SPRING_BOOT_SERVICES:
                yml = root / svc / "src" / "main" / "resources" / "application.yml"
                yml.parent.mkdir(parents=True, exist_ok=True)
                yml.write_text("server:\n  forward-headers-strategy: framework\n", encoding="utf-8")

            res = validate_sb42_feature_adoption.validate_repo(root)
            self.assertFalse(res.valid)
            self.assertEqual(res.services_checked, 5)
            joined = "\n".join(res.errors)
            self.assertIn("missing required token 'DOES NOT BLOCK'", joined)
            self.assertIn("expected 13 scenarios, found 1", joined)
            self.assertIn("forbidden legacy server.forward-headers-strategy", joined)
            self.assertIn("missing server.request.header.forwarded.strategy: framework", joined)
            self.assertIn("missing server.request.header.forwarded.use-prefix: false", joined)
            self.assertIn("missing management.observations.conventions: open-telemetry", joined)
            self.assertIn("missing management.opentelemetry.otlp.endpoint env placeholder", joined)
            self.assertIn("missing management.opentelemetry.otlp.compression env placeholder", joined)
            self.assertIn("missing spring.properties.migrator.fail: on-error", joined)
            self.assertIn("missing spring.kafka.listener.await-async-results-on-stop: true", joined)


if __name__ == "__main__":
    unittest.main()
