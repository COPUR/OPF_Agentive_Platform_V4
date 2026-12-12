import pathlib
import sys
import tempfile
import unittest

sys.path.insert(0, str(pathlib.Path(__file__).resolve().parent))
import validate_sandbox_secrets


class ValidateSandboxSecretsTest(unittest.TestCase):
    def test_validates_externalized_sandbox_secrets_and_env_examples(self):
        repo_root = pathlib.Path(__file__).resolve().parent.parent
        res = validate_sandbox_secrets.validate_repo(repo_root)
        self.assertTrue(res.valid, msg=str(res.errors))
        self.assertEqual(res.checked_files, 7)
        self.assertEqual(validate_sandbox_secrets.main(["--repo-root", str(repo_root)]), 0)

    def test_rejects_plaintext_passwords_and_missing_env_examples(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = pathlib.Path(tmp)
            self.assertEqual(validate_sandbox_secrets.main(["--repo-root", str(root)]), 1)

            for rel in validate_sandbox_secrets.TARGET_FILES:
                p = root / rel
                p.parent.mkdir(parents=True, exist_ok=True)
                p.write_text("POSTGRES_PASSWORD: opfpassword\nKEYCLOAK_ADMIN_PASSWORD: admin\n", encoding="utf-8")

            bad = validate_sandbox_secrets.validate_repo(root)
            self.assertFalse(bad.valid)
            joined = "\n".join(bad.errors)
            self.assertIn("hardcoded plaintext password", joined)
            self.assertIn("secretKeyRef", joined)
            self.assertIn("missing env example template", joined)

            # Insecure legacy literal in .env.example must also fail
            for rel in validate_sandbox_secrets.ENV_EXAMPLES:
                p = root / rel
                p.parent.mkdir(parents=True, exist_ok=True)
                p.write_text("POSTGRES_PASSWORD=opfpassword\n", encoding="utf-8")
            bad_env = validate_sandbox_secrets.validate_repo(root)
            self.assertIn("insecure legacy password literal", "\n".join(bad_env.errors))


if __name__ == "__main__":
    unittest.main()
