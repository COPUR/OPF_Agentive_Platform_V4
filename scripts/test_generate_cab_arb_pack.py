import json
import pathlib
import sys
import tempfile
import unittest

sys.path.insert(0, str(pathlib.Path(__file__).resolve().parent))
import generate_cab_arb_pack


class GenerateCabArbPackTest(unittest.TestCase):
    def test_generates_verified_cab_arb_pack_for_repo(self):
        repo_root = pathlib.Path(__file__).resolve().parent.parent
        with tempfile.TemporaryDirectory() as tmp:
            out_dir = pathlib.Path(tmp)
            result = generate_cab_arb_pack.build_evidence_pack(repo_root, out_dir)
            self.assertTrue(result.valid, msg=str(result.errors))
            self.assertGreaterEqual(len(result.adrs), 1)
            self.assertTrue(result.json_path.is_file())
            self.assertTrue(result.markdown_path.is_file())

            payload = json.loads(result.json_path.read_text(encoding="utf-8"))
            self.assertEqual(payload["status"], "READY_FOR_CAB_ARB")
            self.assertGreaterEqual(len(payload["artifacts"]), 4)
            for item in payload["artifacts"]:
                self.assertEqual(len(item["sha256"]), 64)

            md_text = result.markdown_path.read_text(encoding="utf-8")
            self.assertIn("CAB / ARB Automated Evidence Pack", md_text)
            self.assertIn("READY_FOR_CAB_ARB", md_text)
            self.assertEqual(
                generate_cab_arb_pack.main(["--repo-root", str(repo_root), "--out-dir", str(out_dir), "--verify-only"]),
                0,
            )

    def test_fails_closed_when_mandatory_governance_artifacts_are_missing(self):
        with tempfile.TemporaryDirectory() as tmp:
            empty_root = pathlib.Path(tmp)
            out_dir = empty_root / "out"
            result = generate_cab_arb_pack.build_evidence_pack(empty_root, out_dir)
            self.assertFalse(result.valid)
            self.assertIn("missing required governance artifact", "\n".join(result.errors))
            self.assertEqual(
                generate_cab_arb_pack.main(["--repo-root", str(empty_root), "--out-dir", str(out_dir)]),
                1,
            )


if __name__ == "__main__":
    unittest.main()
