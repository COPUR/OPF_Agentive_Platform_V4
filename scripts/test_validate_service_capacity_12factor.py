import pathlib
import sys
import tempfile
import unittest

sys.path.insert(0, str(pathlib.Path(__file__).resolve().parent))
import validate_service_capacity_12factor


class ValidateServiceCapacity12FactorTest(unittest.TestCase):
    def test_validates_all_opf_services_12factor_and_structured_logging(self):
        repo_root = pathlib.Path(__file__).resolve().parent.parent
        res = validate_service_capacity_12factor.validate_repo(repo_root)
        self.assertTrue(res.valid, msg="\n".join(res.errors))
        self.assertEqual(res.services_checked, 5)
        self.assertGreater(res.java_files_checked, 0)
        self.assertEqual(validate_service_capacity_12factor.main(["--repo-root", str(repo_root)]), 0)

    def test_fails_closed_on_missing_yaml_hardcoded_port_or_console_output(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = pathlib.Path(tmp)
            for service, req_keys in validate_service_capacity_12factor.SERVICE_REQUIRED_KEYS.items():
                yml = root / service / "src/main/resources/application.yml"
                yml.parent.mkdir(parents=True, exist_ok=True)
                lines = []
                for key in req_keys:
                    if key == "server.shutdown":
                        lines.append("server.shutdown: graceful")
                    elif key == "server.port":
                        lines.append("server.port: ${PORT:8080}")
                    elif key.rsplit(".", 1)[-1] in ("uri", "url", "target"):
                        lines.append(f"{key}: ${{ENDPOINT_URL:http://localhost:8080}}")
                    else:
                        lines.append(f"{key}: test-value")
                yml.write_text("\n".join(lines) + "\n", encoding="utf-8")

            ok = validate_service_capacity_12factor.validate_repo(root)
            self.assertTrue(ok.valid, msg="\n".join(ok.errors))

            # Break server.shutdown + server.port + inject console output
            (root / "mediator-layer/src/main/resources/application.yml").write_text(
                "spring:\n  application:\n    name: mediator-layer\nserver:\n  port: 8082\n  shutdown: immediate\n"
                "logging:\n  file:\n    name: /tmp/app.log\n",
                encoding="utf-8",
            )
            bad_java = root / "ai-patterns/src/main/java/com/xbank/opf/patterns/BadConsole.java"
            bad_java.parent.mkdir(parents=True, exist_ok=True)
            bad_java.write_text(
                "class BadConsole { void f() { System.out.println(\"hi\"); } }\n",
                encoding="utf-8",
            )
            (root / "ai-patterns/pom.xml").write_text("<project><dependencies/></project>\n", encoding="utf-8")

            bad = validate_service_capacity_12factor.validate_repo(root)
            self.assertFalse(bad.valid)
            self.assertEqual(validate_service_capacity_12factor.main(["--repo-root", str(root)]), 1)
            joined = "\n".join(bad.errors)
            self.assertIn("server.shutdown must be 'graceful'", joined)
            self.assertIn("server.port must use env placeholder", joined)
            self.assertIn("forbidden local log file config", joined)
            self.assertIn("missing KubernetesHealthProbesController or spring-boot-starter-actuator", joined)
            self.assertIn("raw console output/stacktrace forbidden", joined)

    def test_rejects_deprecated_boot4_spring_data_mongodb_uri(self):
        self.assertIn("spring.mongodb.uri", validate_service_capacity_12factor.SERVICE_REQUIRED_KEYS["ai-patterns"])
        self.assertIn(
            "spring.mongodb.uri",
            validate_service_capacity_12factor.SERVICE_REQUIRED_KEYS["identity-access/party-data-service"],
        )
        self.assertNotIn(
            "spring.data.mongodb.uri",
            validate_service_capacity_12factor.SERVICE_REQUIRED_KEYS["ai-patterns"],
        )
        with tempfile.TemporaryDirectory() as tmp:
            root = pathlib.Path(tmp)
            for service, req_keys in validate_service_capacity_12factor.SERVICE_REQUIRED_KEYS.items():
                yml = root / service / "src/main/resources/application.yml"
                yml.parent.mkdir(parents=True, exist_ok=True)
                lines = []
                for key in req_keys:
                    if key == "server.shutdown":
                        lines.append("server.shutdown: graceful")
                    elif key == "server.port":
                        lines.append("server.port: ${PORT:8080}")
                    elif key.rsplit(".", 1)[-1] in ("uri", "url", "target"):
                        lines.append(f"{key}: ${{ENDPOINT_URL:http://localhost:8080}}")
                    else:
                        lines.append(f"{key}: test-value")
                yml.write_text("\n".join(lines) + "\n", encoding="utf-8")

            legacy_yml = root / "ai-patterns/src/main/resources/application.yml"
            legacy_yml.write_text(
                legacy_yml.read_text(encoding="utf-8").replace(
                    "spring.mongodb.uri",
                    "spring.data.mongodb.uri",
                ),
                encoding="utf-8",
            )
            bad = validate_service_capacity_12factor.validate_repo(root)
            self.assertFalse(bad.valid)
            joined = "\n".join(bad.errors)
            self.assertIn("deprecated Boot 4 key spring.data.mongodb.uri", joined)



if __name__ == "__main__":
    unittest.main()
