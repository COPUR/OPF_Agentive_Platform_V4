import json
import unittest
from pathlib import Path


ROOT = Path(__file__).resolve().parents[1]
PORTALS = (
    "presentation-layer/developer-portal",
    "presentation-layer/internal-hitl-dashboard",
)


class PortalLockfileSyncTest(unittest.TestCase):
    def _assert_min_package_version(self, targets: tuple[str, ...], pkg: str, min_version: tuple[int, ...]) -> None:
        for target in targets:
            lock = json.loads((ROOT / target / "package-lock.json").read_text(encoding="utf-8"))
            direct = f"node_modules/{pkg}"
            suffix = f"/node_modules/{pkg}"
            versions = [
                meta.get("version")
                for name, meta in lock.get("packages", {}).items()
                if name == direct or name.endswith(suffix)
            ]
            self.assertTrue(versions, f"{target}: missing {pkg}")
            for version in versions:
                parsed = tuple(int(part) for part in version.split(".")[: len(min_version)])
                self.assertGreaterEqual(parsed, min_version, f"{target}: {pkg}@{version}")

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
        self._assert_min_package_version((*PORTALS, "opf-nebras-mcp-server"), "cross-spawn", (7, 1, 2))

    def test_minimatch_lock_entries_are_patched(self):
        self._assert_min_package_version(PORTALS, "minimatch", (11, 0, 13))

    def test_high_severity_portal_js_deps_are_patched(self):
        self._assert_min_package_version(PORTALS, "js-yaml", (4, 3, 2))
        self._assert_min_package_version(PORTALS, "browserslist", (4, 29, 6))
        self._assert_min_package_version(PORTALS, "brace-expansion", (5, 1, 2))

    def test_developer_portal_semver_lock_entries_are_patched(self):
        lock = json.loads((ROOT / "presentation-layer/developer-portal/package-lock.json").read_text(encoding="utf-8"))
        versions = [
            meta.get("version", "")
            for name, meta in lock.get("packages", {}).items()
            if name == "node_modules/semver" or name.endswith("/node_modules/semver")
        ]
        self.assertTrue(versions, "developer-portal: missing semver lock entries")
        for version in versions:
            parsed = tuple(int(part) for part in version.split(".")[:3])
            min_ver = (7, 8, 6) if parsed[0] >= 7 else (6, 3, 2)
            self.assertGreaterEqual(parsed, min_ver, f"developer-portal: semver@{version}")


if __name__ == "__main__":
    unittest.main()
