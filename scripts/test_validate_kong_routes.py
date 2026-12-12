import pathlib
import sys
import tempfile
import unittest

sys.path.insert(0, str(pathlib.Path(__file__).resolve().parent))
import validate_kong_routes


class ValidateKongRoutesTest(unittest.TestCase):
    def test_kong_gateway_splits_routes_with_per_route_quotas_and_replay_headers(self):
        repo_root = pathlib.Path(__file__).resolve().parent.parent
        kong_path = repo_root / "infrastructure/sandbox/kong/kong.yml"
        result = validate_kong_routes.validate_file(kong_path)
        self.assertTrue(result.valid, msg=str(result.errors))
        self.assertGreaterEqual(result.route_count, 8)
        self.assertEqual(validate_kong_routes.main(["--config", str(kong_path)]), 0)

    def test_rejects_missing_quota_replay_tags_and_insecure_protocols(self):
        with tempfile.TemporaryDirectory() as tmp:
            bad = pathlib.Path(tmp) / "bad-kong.yml"
            bad.write_text(
                "_format_version: '2.1'\n"
                "services:\n"
                "  - name: bad-service\n"
                "    routes:\n"
                "      - name: bad-route\n"
                "        protocols:\n"
                "          - http\n"
                "        plugins:\n"
                "          - name: acl\n"
                "            config:\n"
                "              allow:\n"
                "                - '*'\n",
                encoding="utf-8",
            )
            res = validate_kong_routes.validate_file(bad)
            self.assertFalse(res.valid)
            joined = "\n".join(res.errors)
            self.assertIn("mtls-auth", joined)
            self.assertIn("https-only", joined)
            self.assertIn("wildcard ACL", joined)
            self.assertIn("rate-limiting quota", joined)
            self.assertEqual(validate_kong_routes.main(["--config", str(bad)]), 1)

            missing = validate_kong_routes.validate_file(pathlib.Path(tmp) / "none.yml")
            self.assertFalse(missing.valid)


if __name__ == "__main__":
    unittest.main()
