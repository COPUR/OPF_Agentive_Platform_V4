import json
import pathlib
import sys
import tempfile
import unittest

sys.path.insert(0, str(pathlib.Path(__file__).resolve().parent))
import validate_openapi


class ValidateOpenApiTest(unittest.TestCase):
    def test_validates_repo_openapi_31_contract_and_cli(self):
        repo_root = pathlib.Path(__file__).resolve().parent.parent
        spec_path = repo_root / "docs/api/opf-agentive-platform-v4-api-contract-v0.1.0-openapi-3.1.yaml"
        result = validate_openapi.validate_file(spec_path)
        self.assertTrue(result.valid, msg=str(result.errors))
        self.assertGreaterEqual(result.path_count, 4)
        self.assertGreaterEqual(result.operation_count, 4)
        self.assertEqual(validate_openapi.main(["--spec", str(spec_path)]), 0)

    def test_rejects_broken_ref_and_invalid_openapi_fields(self):
        with tempfile.TemporaryDirectory() as tmp:
            bad = pathlib.Path(tmp) / "bad-openapi.yaml"
            bad.write_text(
                "# leading comment\n"
                "openapi: 2.0\n"
                "info:\n"
                "  title: ''\n"
                "paths:\n"
                "  /internal/demo: # protected path\n"
                "    get:\n"
                "      operationId: ''\n"
                "      parameters:\n"
                "        - in: query\n"
                "        - simpleItem\n"
                "        -\n"
                "          in: header\n"
                "      requestBody:\n"
                "        required: false\n"
                "        metadata: {}\n"
                "        note: null\n"
                "        count: -1\n"
                "        enabled: true\n"
                "        content:\n"
                "          application/json:\n"
                "            schema:\n"
                "              allOf:\n"
                "                - $ref: '#/components/schemas/MissingSchema'\n"
                "                - $ref: '#/components/schemas/0'\n",
                encoding="utf-8",
            )
            result = validate_openapi.validate_file(bad)
            self.assertFalse(result.valid)
            joined = "\n".join(result.errors)
            self.assertIn("3.1", joined)
            self.assertIn("info.version", joined)
            self.assertIn("MissingSchema", joined)
            self.assertIn("security requirement", joined)
            self.assertEqual(validate_openapi.main(["--spec", str(bad)]), 1)

    def test_validates_json_spec_and_missing_file_edges(self):
        with tempfile.TemporaryDirectory() as tmp:
            missing = pathlib.Path(tmp) / "absent.yaml"
            missing_res = validate_openapi.validate_file(missing)
            self.assertFalse(missing_res.valid)
            self.assertIn("missing spec file", missing_res.errors[0])

            json_spec = pathlib.Path(tmp) / "spec.json"
            payload = {
                "openapi": "3.1.0",
                "info": {"title": "JSON Spec", "version": "1.0.0"},
                "paths": {
                    "/souq/tpps/apply": {"post": {"operationId": "a", "security": [{"BearerAuth": []}], "responses": {"200": {"description": "ok"}}}},
                    "/internal/sca/consent": {"post": {"operationId": "b", "security": [{"BearerAuth": []}], "responses": {"201": {"description": "ok"}}}},
                    "/internal/keycloak/provision": {"post": {"operationId": "c", "security": [{"BearerAuth": []}], "responses": {"201": {"description": "ok"}}}},
                },
            }
            json_spec.write_text(json.dumps(payload), encoding="utf-8")
            res = validate_openapi.validate_file(json_spec)
            self.assertTrue(res.valid, msg=str(res.errors))


if __name__ == "__main__":
    unittest.main()
