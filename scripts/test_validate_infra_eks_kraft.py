import pathlib
import sys
import tempfile
import unittest

sys.path.insert(0, str(pathlib.Path(__file__).resolve().parent))
import validate_infra_eks_kraft


class ValidateInfraEksKraftTest(unittest.TestCase):
    def test_validates_eks_terraform_naming_and_kraft_kafka_manifests(self):
        repo_root = pathlib.Path(__file__).resolve().parent.parent
        res = validate_infra_eks_kraft.validate_repo(repo_root)
        self.assertTrue(res.valid, msg=str(res.errors))
        self.assertEqual(res.checks_passed, 3)
        self.assertEqual(validate_infra_eks_kraft.main(["--repo-root", str(repo_root)]), 0)

    def test_rejects_mismatched_rosa_naming_or_zookeeper_kafka(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = pathlib.Path(tmp)
            self.assertEqual(validate_infra_eks_kraft.main(["--repo-root", str(root)]), 1)

            (root / "infrastructure/terraform").mkdir(parents=True)
            (root / "infrastructure/sandbox").mkdir(parents=True)
            (root / "infrastructure/openshift").mkdir(parents=True)
            (root / "infrastructure/terraform/main.tf").write_text(
                'resource "aws_eks_cluster" "rosa_cluster" { name = "opf-rosa-cluster" }\n',
                encoding="utf-8",
            )
            (root / "infrastructure/sandbox/docker-compose.yml").write_text(
                "services:\n  zookeeper:\n    image: confluentinc/cp-zookeeper:7.4.0\n",
                encoding="utf-8",
            )
            (root / "infrastructure/openshift/03-temporal-kafka.yaml").write_text(
                "env:\n  - name: KAFKA_ZOOKEEPER_CONNECT\n    value: zookeeper:2181\n",
                encoding="utf-8",
            )
            bad = validate_infra_eks_kraft.validate_repo(root)
            self.assertFalse(bad.valid)
            joined = "\n".join(bad.errors)
            self.assertIn("rosa", joined)
            self.assertIn("Zookeeper", joined)
            self.assertIn("KAFKA_PROCESS_ROLES", joined)


if __name__ == "__main__":
    unittest.main()
