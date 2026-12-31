import pathlib
import sys
import tempfile
import unittest

sys.path.insert(0, str(pathlib.Path(__file__).resolve().parent))
import validate_java_dockerfiles


class ValidateJavaDockerfilesTest(unittest.TestCase):
    def test_validates_all_five_repo_java_service_dockerfiles_and_compose(self):
        repo_root = pathlib.Path(__file__).resolve().parent.parent
        result = validate_java_dockerfiles.validate_repo(repo_root)
        self.assertTrue(result.valid, msg="\n".join(result.errors))
        self.assertEqual(result.services_checked, 5)
        self.assertEqual(result.dockerignores_checked, 6)
        self.assertEqual(validate_java_dockerfiles.main(["--repo-root", str(repo_root)]), 0)

    def test_rejects_missing_and_non_compliant_dockerfiles_fail_closed(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = pathlib.Path(tmp)
            res_missing = validate_java_dockerfiles.validate_repo(root)
            self.assertFalse(res_missing.valid)
            self.assertEqual(validate_java_dockerfiles.main(["--repo-root", str(root)]), 1)

            # Create a bad Dockerfile violating every rule
            svc_dir = root / "ai-patterns"
            svc_dir.mkdir(parents=True)
            (svc_dir / "Dockerfile").write_text(
                "FROM eclipse-temurin:21-jre-alpine:latest\n"
                "ENV API_SECRET=supersecretvalue123456\n"
                "USER root\n"
                "CMD mvn spring-boot:run\n",
                encoding="utf-8",
            )
            (svc_dir / ".dockerignore").write_text("*.tmp\n", encoding="utf-8")
            (root / ".dockerignore").write_text("*.tmp\n", encoding="utf-8")
            compose_dir = root / "infrastructure" / "sandbox"
            compose_dir.mkdir(parents=True)
            (compose_dir / "docker-compose.java-services.yml").write_text(
                "version: '3.8'\nservices:\n  ai-patterns:\n    image: foo:latest\n",
                encoding="utf-8",
            )

            res_bad = validate_java_dockerfiles.validate_repo(root)
            self.assertFalse(res_bad.valid)
            joined = "\n".join(res_bad.errors)
            self.assertIn("multi-stage", joined)
            self.assertIn("@sha256:", joined)
            self.assertIn("non-root", joined)
            self.assertIn("secret", joined.lower())
            self.assertIn("HEALTHCHECK", joined)
            self.assertIn("STOPSIGNAL SIGTERM", joined)
            self.assertIn(".dockerignore", joined)
            self.assertIn("version:", joined)


if __name__ == "__main__":
    unittest.main()
