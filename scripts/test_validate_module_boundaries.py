import pathlib
import sys
import tempfile
import unittest

sys.path.insert(0, str(pathlib.Path(__file__).resolve().parent))
import validate_module_boundaries


class ValidateModuleBoundariesTest(unittest.TestCase):
    def test_enforces_zero_cross_module_leaks_and_locks_baseline_hexagonal_debt(self):
        repo_root = pathlib.Path(__file__).resolve().parent.parent
        res = validate_module_boundaries.validate_repo(repo_root)
        self.assertTrue(res.valid, msg=str(res.errors))
        self.assertEqual(res.modules_checked, 6)
        self.assertEqual(res.cross_module_violations, 0)
        self.assertEqual(res.new_hexagonal_violations, 0)
        self.assertEqual(validate_module_boundaries.main(["--repo-root", str(repo_root)]), 0)

    def test_fails_closed_on_cross_module_pom_java_import_or_new_domain_leak(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = pathlib.Path(tmp)
            for mod, pkg in validate_module_boundaries.MODULE_PACKAGES.items():
                src_dir = root / mod / "src/main/java" / pkg.replace(".", "/") / "domain/model"
                src_dir.mkdir(parents=True)
                (root / mod / "pom.xml").write_text(f"<project><groupId>com.xbank.opf</groupId><artifactId>{mod.split('/')[-1]}</artifactId></project>", encoding="utf-8")
                (src_dir / "CleanEntity.java").write_text(f"package {pkg}.domain.model;\npublic class CleanEntity {{}}\n", encoding="utf-8")

            ok = validate_module_boundaries.validate_repo(root)
            self.assertTrue(ok.valid, msg=str(ok.errors))

            # Inject forbidden POM dependency + cross-module Java import + framework-in-domain leak
            (root / "mediator-layer/pom.xml").write_text(
                "<project><dependencies><dependency><groupId>com.xbank.opf</groupId><artifactId>cognitive-layer</artifactId></dependency></dependencies></project>",
                encoding="utf-8",
            )
            bad_file = root / "ai-patterns/src/main/java/com/xbank/opf/patterns/domain/model/Leaky.java"
            bad_file.parent.mkdir(parents=True, exist_ok=True)
            bad_file.write_text(
                "package com.xbank.opf.patterns.domain.model;\n"
                "import com.xbank.opf.acl.domain.model.ProviderAccount;\n"
                "import org.springframework.stereotype.Service;\n",
                encoding="utf-8",
            )

            bad = validate_module_boundaries.validate_repo(root)
            self.assertFalse(bad.valid)
            self.assertEqual(validate_module_boundaries.main(["--repo-root", str(root)]), 1)
            joined = "\n".join(bad.errors)
            self.assertIn("POM cross-module", joined)
            self.assertIn("cross-module import", joined)
            self.assertIn("domain/application leak", joined)


if __name__ == "__main__":
    unittest.main()
