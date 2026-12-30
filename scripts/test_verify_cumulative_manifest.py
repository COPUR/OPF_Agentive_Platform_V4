import pathlib
import sys
import tempfile
import unittest

sys.path.insert(0, str(pathlib.Path(__file__).resolve().parent))
import verify_cumulative_manifest


class VerifyCumulativeManifestTest(unittest.TestCase):
    def test_validates_repo_mvp3_manifest_sources(self):
        repo_root = pathlib.Path(__file__).resolve().parent.parent
        manifest = repo_root / "regression" / "MVP-3.manifest"
        junit_entries, node_entries = verify_cumulative_manifest.parse_manifest(manifest)
        self.assertGreaterEqual(len(junit_entries), 30)
        self.assertGreaterEqual(len(node_entries), 4)
        self.assertEqual(
            verify_cumulative_manifest.verify_sources(junit_entries, node_entries, repo_root),
            [],
        )
        self.assertEqual(
            verify_cumulative_manifest.main(
                ["--manifest", "regression/MVP-3.manifest", "--repo-root", str(repo_root), "--source-only"]
            ),
            0,
        )

    def test_validates_surefire_and_jacoco_reports_and_fails_on_gaps(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = pathlib.Path(tmp)
            test_java = root / "svc" / "src" / "test" / "java" / "pkg" / "SampleTest.java"
            test_java.parent.mkdir(parents=True)
            test_java.write_text("class SampleTest { @Test void passCase() {} }\n", encoding="utf-8")

            node_js = root / "ui" / "sample.test.mjs"
            node_js.parent.mkdir(parents=True)
            node_js.write_text("test('ok', () => {});\n", encoding="utf-8")

            manifest = root / "MVP-3.manifest"
            manifest.write_text(
                "[junit_unit_integration_contract_tests]\n"
                "svc | pkg.SampleTest#passCase() | @mvp,@OF-J1 | PASS\n"
                "[frontend_and_node_suites]\n"
                "ui | ui/sample.test.mjs | @mvp | PASS\n",
                encoding="utf-8",
            )

            sf_dir = root / "surefire"
            sf_dir.mkdir()
            (sf_dir / "TEST-pkg.SampleTest.xml").write_text(
                '<testsuite tests="1"><testcase classname="pkg.SampleTest" name="passCase()"/></testsuite>',
                encoding="utf-8",
            )
            jacoco = root / "jacoco.xml"
            jacoco.write_text(
                '<report><counter type="LINE" missed="8" covered="92"/></report>',
                encoding="utf-8",
            )

            self.assertEqual(
                verify_cumulative_manifest.main(
                    [
                        "--manifest",
                        str(manifest),
                        "--repo-root",
                        str(root),
                        "--surefire-dir",
                        str(sf_dir),
                        "--cumulative-surefire-dir",
                        str(sf_dir),
                        "--jacoco-xml",
                        str(jacoco),
                    ]
                ),
                0,
            )

            # Fail closed on @Disabled and skipped Surefire XML
            test_java.write_text("class SampleTest { @Disabled @Test void passCase() {} }\n", encoding="utf-8")
            (sf_dir / "TEST-pkg.SampleTest.xml").write_text(
                '<testsuite tests="1"><testcase classname="pkg.SampleTest" name="passCase"><skipped/></testcase></testsuite>',
                encoding="utf-8",
            )
            node_js.write_text("test.skip('bad', () => {});\n", encoding="utf-8")
            self.assertEqual(
                verify_cumulative_manifest.main(
                    [
                        "--manifest",
                        str(manifest),
                        "--repo-root",
                        str(root),
                        "--surefire-dir",
                        str(sf_dir),
                    ]
                ),
                1,
            )

    def test_validates_gherkin_manifest_and_cucumber_xml_failures(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = pathlib.Path(tmp)
            feat = root / "opf" / "sample.feature"
            feat.parent.mkdir(parents=True)
            feat.write_text("@OF-J1 @mvp\nFeature: Sample\n  @skip\n  Scenario: S\n", encoding="utf-8")
            manifest = root / "manifest.txt"
            manifest.write_text(
                "[gherkin_cucumber_acceptance_scenarios]\n"
                "svc | opf/sample.feature#OF-J1 | @OF-J1,@MISSING | PASS\n"
                "svc | opf/missing.feature#OF-J2 | @OF-J2 | PASS\n"
                "svc | opf/sample.feature#OF-J3 | @OF-J3 | SKIP\n",
                encoding="utf-8",
            )
            entries = verify_cumulative_manifest.parse_gherkin_manifest(manifest)
            errs = verify_cumulative_manifest.verify_gherkin_sources(entries, root)
            self.assertGreaterEqual(len(errs), 4)
            sf_dir = root / "sf"
            sf_dir.mkdir()
            (sf_dir / "TEST-cucumber-opf-journeys.xml").write_text(
                '<testsuite tests="1" failures="1" errors="0" skipped="0"/>', encoding="utf-8"
            )
            self.assertEqual(
                verify_cumulative_manifest.main(
                    ["--manifest", str(manifest), "--repo-root", str(root), "--surefire-dir", str(sf_dir)]
                ),
                1,
            )


if __name__ == "__main__":
    unittest.main()
