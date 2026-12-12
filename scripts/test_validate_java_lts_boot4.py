import pathlib
import sys
import tempfile
import unittest

sys.path.insert(0, str(pathlib.Path(__file__).resolve().parent))
import validate_java_lts_boot4


class ValidateJavaLtsBoot4Test(unittest.TestCase):
    def _write_workflow(self, root: pathlib.Path, java_version: str = "25", distribution: str = "temurin") -> None:
        wf_dir = root / ".github" / "workflows"
        wf_dir.mkdir(parents=True, exist_ok=True)
        (wf_dir / "opf-devsecops-v4.yml").write_text(
            "jobs:\n"
            "  java-tdd:\n"
            "    steps:\n"
            "      - uses: actions/setup-java@v4\n"
            "        with:\n"
            f"          distribution: {distribution}\n"
            f"          java-version: \"{java_version}\"\n",
            encoding="utf-8",
        )

    def test_validates_repo_uses_spring_boot_4_1_and_latest_java_lts_25(self):
        self.assertEqual(validate_java_lts_boot4.LATEST_JAVA_LTS, "25")
        self.assertEqual(validate_java_lts_boot4.LATEST_JAVA_LTS_CLASS_MAJOR, 69)
        self.assertGreaterEqual(validate_java_lts_boot4.MIN_SPRING_BOOT_VERSION, (4, 1, 3))
        repo_root = pathlib.Path(__file__).resolve().parent.parent
        res = validate_java_lts_boot4.validate_repo(repo_root)
        self.assertTrue(res.valid, msg=str(res.errors))
        self.assertEqual(res.spring_boot_modules_verified, 5)
        self.assertEqual(res.java_lts_modules_verified, 6)
        self.assertEqual(validate_java_lts_boot4.main(["--repo-root", str(repo_root)]), 0)

    def test_verifies_compiled_classfile_major_69_and_rejects_java_21_or_26(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = pathlib.Path(tmp)
            self._write_workflow(root, java_version="25", distribution="temurin")
            for mod in validate_java_lts_boot4.ALL_JAVA_MODULES:
                (root / mod / "target" / "classes").mkdir(parents=True)
                pom_xml = (
                    "<project><parent><artifactId>spring-boot-starter-parent</artifactId>"
                    "<version>4.1.3</version></parent>"
                    "<properties><java.version>25</java.version></properties></project>"
                    if mod in validate_java_lts_boot4.SPRING_BOOT_MODULES
                    else (
                        "<project><properties><maven.compiler.release>25</maven.compiler.release>"
                        "<maven.compiler.source>25</maven.compiler.source>"
                        "<maven.compiler.target>25</maven.compiler.target></properties></project>"
                    )
                )
                (root / mod / "pom.xml").write_text(pom_xml, encoding="utf-8")
                (root / mod / "target" / "classes" / "Sample.class").write_bytes(
                    b"\xca\xfe\xba\xbe\x00\x00\x00\x45"  # major 69 = Java 25 LTS
                )

            ok = validate_java_lts_boot4.validate_repo(root, check_classfiles=True)
            self.assertTrue(ok.valid, msg=str(ok.errors))
            self.assertEqual(ok.checked_classfiles, 6)

            # Mutate one classfile to major 65 (Java 21) -> must fail closed
            (root / "ai-patterns" / "target" / "classes" / "Sample.class").write_bytes(
                b"\xca\xfe\xba\xbe\x00\x00\x00\x41"
            )
            bad_21 = validate_java_lts_boot4.validate_repo(root, check_classfiles=True)
            self.assertFalse(bad_21.valid)
            self.assertIn("major 69", "\n".join(bad_21.errors))

            # Mutate one classfile to major 70 (non-LTS Java 26) -> must fail closed
            (root / "ai-patterns" / "target" / "classes" / "Sample.class").write_bytes(
                b"\xca\xfe\xba\xbe\x00\x00\x00\x46"
            )
            bad_26 = validate_java_lts_boot4.validate_repo(root, check_classfiles=True)
            self.assertFalse(bad_26.valid)
            self.assertIn("major 69", "\n".join(bad_26.errors))
            self.assertEqual(validate_java_lts_boot4.main(["--repo-root", str(root), "--check-classfiles"]), 1)

            # Restore classfile major 69 and test non-LTS workflow version "26" -> must fail closed
            (root / "ai-patterns" / "target" / "classes" / "Sample.class").write_bytes(
                b"\xca\xfe\xba\xbe\x00\x00\x00\x45"
            )
            self._write_workflow(root, java_version="26", distribution="temurin")
            bad_wf = validate_java_lts_boot4.validate_repo(root, check_classfiles=False)
            self.assertFalse(bad_wf.valid)
            self.assertIn("25", "\n".join(bad_wf.errors))

            # Empty repo fails closed for missing POMs & workflow
            with tempfile.TemporaryDirectory() as empty_dir:
                empty_res = validate_java_lts_boot4.validate_repo(pathlib.Path(empty_dir))
                self.assertFalse(empty_res.valid)
                self.assertIn("missing pom.xml", "\n".join(empty_res.errors))

            with self.assertRaises(ValueError):
                validate_java_lts_boot4.read_classfile_major(root / "ai-patterns" / "pom.xml")

            # Downgrade one module to Boot 4.1.2 -> must fail closed on minimum 4.1.3 patch
            (root / "ai-patterns" / "pom.xml").write_text(
                "<project><parent><artifactId>spring-boot-starter-parent</artifactId>"
                "<version>4.1.2</version></parent>"
                "<properties><java.version>25</java.version></properties></project>",
                encoding="utf-8",
            )
            self._write_workflow(root, java_version="25", distribution="temurin")
            stale_boot = validate_java_lts_boot4.validate_repo(root, check_classfiles=False)
            self.assertFalse(stale_boot.valid)
            self.assertIn("4.1.3", "\n".join(stale_boot.errors))

    def test_rejects_legacy_jackson2_databind_imports_while_allowing_annotations(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = pathlib.Path(tmp)
            self._write_workflow(root, java_version="25", distribution="temurin")
            for mod in validate_java_lts_boot4.ALL_JAVA_MODULES:
                (root / mod / "src" / "main" / "java" / "com" / "xbank").mkdir(parents=True)
                pom_xml = (
                    "<project><parent><artifactId>spring-boot-starter-parent</artifactId>"
                    "<version>4.1.3</version></parent>"
                    "<properties><java.version>25</java.version></properties></project>"
                    if mod in validate_java_lts_boot4.SPRING_BOOT_MODULES
                    else "<project><properties><maven.compiler.release>25</maven.compiler.release></properties></project>"
                )
                (root / mod / "pom.xml").write_text(pom_xml, encoding="utf-8")

            clean_java = root / "ai-patterns" / "src" / "main" / "java" / "com" / "xbank" / "CleanDto.java"
            clean_java.write_text(
                "package com.xbank;\n"
                "import com.fasterxml.jackson.annotation.JsonProperty;\n"
                "import tools.jackson.databind.ObjectMapper;\n"
                "class CleanDto { ObjectMapper m; }\n",
                encoding="utf-8",
            )
            ok = validate_java_lts_boot4.validate_repo(root, check_classfiles=False)
            self.assertTrue(ok.valid, msg=str(ok.errors))

            legacy_java = root / "ai-patterns" / "src" / "test" / "java" / "com" / "xbank" / "LegacyTest.java"
            legacy_java.parent.mkdir(parents=True, exist_ok=True)
            legacy_java.write_text(
                "package com.xbank;\n"
                "import com.fasterxml.jackson.databind.ObjectMapper;\n"
                "class LegacyTest {}\n",
                encoding="utf-8",
            )
            bad = validate_java_lts_boot4.validate_repo(root, check_classfiles=False)
            self.assertFalse(bad.valid)
            self.assertIn("com.fasterxml.jackson.databind", "\n".join(bad.errors))

    def test_rejects_legacy_boot3_and_javaee_source_idioms(self):
        legacy_cases = (
            ("org.springframework.retry", "import org.springframework.retry.annotation.Backoff;\nclass A {}\n"),
            ("javax.servlet", "import javax.servlet.Filter;\nclass B {}\n"),
            ("javax.persistence", "import javax.persistence.Entity;\nclass C {}\n"),
            ("javax.validation", "import javax.validation.constraints.NotNull;\nclass D {}\n"),
            ("@MockBean", "class E { @MockBean String dep; }\n"),
            ("@SpyBean", "class F { @SpyBean String dep; }\n"),
            ("WebSecurityConfigurerAdapter", "class G extends WebSecurityConfigurerAdapter {}\n"),
        )
        for token, source in legacy_cases:
            with self.subTest(token=token), tempfile.TemporaryDirectory() as tmp:
                root = pathlib.Path(tmp)
                self._write_workflow(root, java_version="25", distribution="temurin")
                for mod in validate_java_lts_boot4.ALL_JAVA_MODULES:
                    (root / mod / "src" / "main" / "java" / "com" / "xbank").mkdir(parents=True)
                    pom_xml = (
                        "<project><parent><artifactId>spring-boot-starter-parent</artifactId>"
                        "<version>4.1.3</version></parent>"
                        "<properties><java.version>25</java.version></properties></project>"
                        if mod in validate_java_lts_boot4.SPRING_BOOT_MODULES
                        else "<project><properties><maven.compiler.release>25</maven.compiler.release></properties></project>"
                    )
                    (root / mod / "pom.xml").write_text(pom_xml, encoding="utf-8")
                bad_file = root / "ai-patterns" / "src" / "main" / "java" / "com" / "xbank" / "LegacyIdiom.java"
                bad_file.write_text("package com.xbank;\n" + source, encoding="utf-8")
                res = validate_java_lts_boot4.validate_repo(root, check_classfiles=False)
                self.assertFalse(res.valid, msg=f"expected failure for {token}")
                self.assertIn(token, "\n".join(res.errors))

    def test_rejects_classic_boot3_starters_while_allowing_modular_starters(self):
        classic_starters = (
            "spring-boot-starter-web",
            "spring-boot-starter-oauth2-resource-server",
            "spring-boot-starter-oauth2-client",
            "spring-boot-starter-oauth2-authorization-server",
            "spring-boot-starter-aop",
        )
        for starter in classic_starters:
            with self.subTest(starter=starter), tempfile.TemporaryDirectory() as tmp:
                root = pathlib.Path(tmp)
                self._write_workflow(root, java_version="25", distribution="temurin")
                for mod in validate_java_lts_boot4.ALL_JAVA_MODULES:
                    (root / mod / "src" / "main" / "java" / "com" / "xbank").mkdir(parents=True)
                    deps = (
                        f"<dependencies><dependency><groupId>org.springframework.boot</groupId>"
                        f"<artifactId>{starter}</artifactId></dependency></dependencies>"
                        if mod == "ai-patterns"
                        else (
                            "<dependencies>"
                            "<dependency><artifactId>spring-boot-starter-webmvc</artifactId></dependency>"
                            "<dependency><artifactId>spring-boot-starter-security-oauth2-resource-server</artifactId></dependency>"
                            "<dependency><artifactId>spring-boot-starter-webmvc-test</artifactId></dependency>"
                            "</dependencies>"
                        )
                    )
                    pom_xml = (
                        f"<project><parent><artifactId>spring-boot-starter-parent</artifactId>"
                        f"<version>4.1.3</version></parent>"
                        f"<properties><java.version>25</java.version></properties>{deps}</project>"
                        if mod in validate_java_lts_boot4.SPRING_BOOT_MODULES
                        else "<project><properties><maven.compiler.release>25</maven.compiler.release></properties></project>"
                    )
                    (root / mod / "pom.xml").write_text(pom_xml, encoding="utf-8")
                res = validate_java_lts_boot4.validate_repo(root, check_classfiles=False)
                self.assertFalse(res.valid, msg=f"expected failure for classic starter {starter}")
                self.assertIn(starter, "\n".join(res.errors))


if __name__ == "__main__":
    unittest.main()
