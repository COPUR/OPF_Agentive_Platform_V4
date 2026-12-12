import pathlib
import sys
import tempfile
import unittest

sys.path.insert(0, str(pathlib.Path(__file__).resolve().parent))
import validate_java26_boot4


class ValidateJava26Boot4Test(unittest.TestCase):
    def test_validates_repo_uses_spring_boot_4_1_and_java_26_release(self):
        repo_root = pathlib.Path(__file__).resolve().parent.parent
        res = validate_java26_boot4.validate_repo(repo_root)
        self.assertTrue(res.valid, msg=str(res.errors))
        self.assertEqual(res.spring_boot_modules_verified, 5)
        self.assertEqual(res.java26_modules_verified, 6)
        self.assertEqual(validate_java26_boot4.main(["--repo-root", str(repo_root)]), 0)

    def test_verifies_compiled_classfile_major_70_and_rejects_java_21_bytecode(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = pathlib.Path(tmp)
            for mod in validate_java26_boot4.ALL_JAVA_MODULES:
                (root / mod / "target" / "classes").mkdir(parents=True)
                pom_xml = (
                    "<project><parent><artifactId>spring-boot-starter-parent</artifactId>"
                    "<version>4.1.2</version></parent>"
                    "<properties><java.version>26</java.version></properties></project>"
                    if mod in validate_java26_boot4.SPRING_BOOT_MODULES
                    else "<project><properties><maven.compiler.release>26</maven.compiler.release></properties></project>"
                )
                (root / mod / "pom.xml").write_text(pom_xml, encoding="utf-8")
                (root / mod / "target" / "classes" / "Sample.class").write_bytes(
                    b"\xca\xfe\xba\xbe\x00\x00\x00\x46"  # major 70 = Java 26
                )

            ok = validate_java26_boot4.validate_repo(root, check_classfiles=True)
            self.assertTrue(ok.valid, msg=str(ok.errors))
            self.assertEqual(ok.checked_classfiles, 6)

            # Mutate one classfile to major 65 (Java 21) -> must fail closed
            (root / "ai-patterns" / "target" / "classes" / "Sample.class").write_bytes(
                b"\xca\xfe\xba\xbe\x00\x00\x00\x41"
            )
            bad = validate_java26_boot4.validate_repo(root, check_classfiles=True)
            self.assertFalse(bad.valid)
            self.assertIn("major 70", "\n".join(bad.errors))
            self.assertEqual(validate_java26_boot4.main(["--repo-root", str(root), "--check-classfiles"]), 1)

            # Empty repo fails closed for missing POMs
            with tempfile.TemporaryDirectory() as empty_dir:
                empty_res = validate_java26_boot4.validate_repo(pathlib.Path(empty_dir))
                self.assertFalse(empty_res.valid)
                self.assertIn("missing pom.xml", "\n".join(empty_res.errors))

            with self.assertRaises(ValueError):
                validate_java26_boot4.read_classfile_major(root / "ai-patterns" / "pom.xml")


if __name__ == "__main__":
    unittest.main()
