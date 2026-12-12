import json
import unittest
from pathlib import Path


ROOT = Path(__file__).resolve().parents[1]
PORTALS = (
    "presentation-layer/developer-portal",
    "presentation-layer/internal-hitl-dashboard",
)


class PortalLockfileSyncTest(unittest.TestCase):
    def test_picomatch_lock_entries_are_major_4(self):
        for portal in PORTALS:
            lock = json.loads((ROOT / portal / "package-lock.json").read_text(encoding="utf-8"))
            versions = []
            for name, meta in lock.get("packages", {}).items():
                if name == "node_modules/picomatch" or name.endswith("/node_modules/picomatch"):
                    versions.append(meta.get("version"))
            self.assertIn("4.0.7", versions, portal)
            self.assertTrue(all(version for version in versions), portal)

    def test_cross_spawn_lock_entries_are_patched(self):
        targets = (*PORTALS, "opf-nebras-mcp-server")
        for target in targets:
            lock = json.loads((ROOT / target / "package-lock.json").read_text(encoding="utf-8"))
            versions = []
            for name, meta in lock.get("packages", {}).items():
                if name == "node_modules/cross-spawn" or name.endswith("/node_modules/cross-spawn"):
                    versions.append(meta.get("version"))
            self.assertTrue(versions, target)
            for version in versions:
                parsed = tuple(int(part) for part in version.split(".")[:3])
                self.assertGreaterEqual(parsed, (7, 1, 2), f"{target}: {version}")


if __name__ == "__main__":
    unittest.main()
