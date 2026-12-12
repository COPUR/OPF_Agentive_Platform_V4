import pathlib
import sys
import tempfile
import unittest

sys.path.insert(0, str(pathlib.Path(__file__).resolve().parent))
import validate_k8s_resilience


class ValidateK8sResilienceTest(unittest.TestCase):
    def test_openshift_manifests_include_pdb_hpa_networkpolicy_and_dr_jvm_runbook(self):
        repo_root = pathlib.Path(__file__).resolve().parent.parent
        res = validate_k8s_resilience.validate_repo(repo_root)
        self.assertTrue(res.valid, msg=str(res.errors))
        self.assertGreaterEqual(res.pdb_count, 4)
        self.assertGreaterEqual(res.hpa_count, 4)
        self.assertGreaterEqual(res.netpol_count, 5)
        self.assertEqual(validate_k8s_resilience.main(["--repo-root", str(repo_root)]), 0)

    def test_rejects_missing_policies_weak_hpa_and_incomplete_runbook(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = pathlib.Path(tmp)
            missing_res = validate_k8s_resilience.validate_repo(root)
            self.assertFalse(missing_res.valid)
            self.assertEqual(validate_k8s_resilience.main(["--repo-root", str(root)]), 1)

            (root / "infrastructure/openshift").mkdir(parents=True)
            (root / "docs/runbooks").mkdir(parents=True)
            (root / "infrastructure/openshift/06-pdb-hpa-netpol.yaml").write_text(
                "---\n"
                "kind: HorizontalPodAutoscaler\n"
                "metadata:\n"
                "  name: party-data-service-hpa\n"
                "spec:\n"
                "  minReplicas: 1\n",
                encoding="utf-8",
            )
            (root / "docs/runbooks/dr-bcp-and-jvm-sizing-v4.md").write_text("incomplete\n", encoding="utf-8")

            bad = validate_k8s_resilience.validate_repo(root)
            self.assertFalse(bad.valid)
            joined = "\n".join(bad.errors)
            self.assertIn("PodDisruptionBudget", joined)
            self.assertIn("minReplicas >= 2", joined)
            self.assertIn("default-deny-all", joined)
            self.assertIn("runbook missing required section/flag", joined)


if __name__ == "__main__":
    unittest.main()
