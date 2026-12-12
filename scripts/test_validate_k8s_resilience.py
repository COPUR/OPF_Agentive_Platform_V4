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
        self.assertGreaterEqual(res.pdb_count, 6)
        self.assertGreaterEqual(res.hpa_count, 6)
        self.assertGreaterEqual(res.netpol_count, 9)
        self.assertEqual(validate_k8s_resilience.main(["--repo-root", str(repo_root)]), 0)

    def test_rejects_missing_policies_weak_hpa_permissive_netpol_and_incomplete_runbook(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = pathlib.Path(tmp)
            missing_res = validate_k8s_resilience.validate_repo(root)
            self.assertFalse(missing_res.valid)
            self.assertEqual(validate_k8s_resilience.main(["--repo-root", str(root)]), 1)

            (root / "infrastructure/openshift").mkdir(parents=True)
            (root / "docs/runbooks").mkdir(parents=True)
            (root / "infrastructure/openshift/06-pdb-hpa-netpol.yaml").write_text(
                "---\n"
                "kind: PodDisruptionBudget\n"
                "metadata:\n"
                "  name: party-data-service-pdb\n"
                "spec:\n"
                "  minAvailable: 0\n"
                "---\n"
                "kind: HorizontalPodAutoscaler\n"
                "metadata:\n"
                "  name: party-data-service-hpa\n"
                "spec:\n"
                "  minReplicas: 1\n"
                "---\n"
                "kind: NetworkPolicy\n"
                "metadata:\n"
                "  name: default-deny-all\n"
                "spec:\n"
                "  podSelector:\n"
                "    matchLabels:\n"
                "      app: wrong\n"
                "  ingress:\n"
                "    - from:\n"
                "        - ipBlock:\n"
                "            cidr: 0.0.0.0/0\n",
                encoding="utf-8",
            )
            missing_runbook = validate_k8s_resilience.validate_repo(root)
            self.assertFalse(missing_runbook.valid)
            self.assertIn("missing DR/BCP & JVM runbook", "\n".join(missing_runbook.errors))

            (root / "docs/runbooks/dr-bcp-and-jvm-sizing-v4.md").write_text("incomplete\n", encoding="utf-8")

            bad = validate_k8s_resilience.validate_repo(root)
            self.assertFalse(bad.valid)
            joined = "\n".join(bad.errors)
            self.assertIn("minAvailable >= 1", joined)
            self.assertIn("minReplicas >= 2", joined)
            self.assertIn("stabilizationWindowSeconds", joined)
            self.assertIn("default-deny-all must set podSelector: {}", joined)
            self.assertIn("allow-dns-egress", joined)
            self.assertIn("0.0.0.0/0", joined)
            self.assertIn("runbook missing required section/flag", joined)


if __name__ == "__main__":
    unittest.main()
