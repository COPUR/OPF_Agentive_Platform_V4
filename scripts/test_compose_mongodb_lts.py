import re
import unittest
from pathlib import Path


REPO_ROOT = Path(__file__).resolve().parent.parent
COMPOSE_FILES = (
    REPO_ROOT / "identity-access" / "docker-compose.yml",
    REPO_ROOT / "infrastructure" / "sandbox" / "docker-compose.yml",
)
RUNBOOK_FILE = REPO_ROOT / "docs" / "runbooks" / "mongodb-major-upgrade-fcv.md"
MONGO_IMAGE_PATTERN = re.compile(r"^\s*image:\s*mongo:(\S+)\s*$", re.MULTILINE)
MONGO_LTS_TAG_PATTERN = re.compile(r"^8\.0\.(\d+)$")
MINIMUM_PATCH = 38  # 8.0.38 is the approved LTS baseline; 8.0.37 and older are rejected


class ComposeMongoDbLtsTest(unittest.TestCase):
    def test_compose_files_pin_consistent_mongodb_8_0_lts_tag(self):
        discovered_tags: dict[str, str] = {}

        for compose_path in COMPOSE_FILES:
            self.assertTrue(compose_path.is_file(), f"Missing compose file: {compose_path}")
            content = compose_path.read_text(encoding="utf-8")
            matches = MONGO_IMAGE_PATTERN.findall(content)
            self.assertEqual(
                1,
                len(matches),
                f"Expected exactly one mongo image declaration in {compose_path}, found {matches}",
            )
            tag = matches[0]
            self.assertRegex(
                tag,
                MONGO_LTS_TAG_PATTERN,
                f"MongoDB image in {compose_path} must be pinned to 8.0.x LTS, found mongo:{tag}",
            )
            self.assertFalse(
                tag.startswith("8.2."),
                f"MongoDB image in {compose_path} must not use EOL 8.2.x track: mongo:{tag}",
            )
            patch = int(MONGO_LTS_TAG_PATTERN.match(tag).group(1))
            self.assertGreaterEqual(
                patch,
                MINIMUM_PATCH,
                f"MongoDB image in {compose_path} must be at least mongo:8.0.{MINIMUM_PATCH}, found mongo:{tag}",
            )
            discovered_tags[str(compose_path.relative_to(REPO_ROOT))] = tag

        self.assertEqual(
            1,
            len(set(discovered_tags.values())),
            f"Compose files must pin the same MongoDB LTS tag, found: {discovered_tags}",
        )

    def test_fcv_upgrade_runbook_matches_pinned_lts_tag_and_sequence(self):
        self.assertTrue(RUNBOOK_FILE.is_file(), f"Missing runbook: {RUNBOOK_FILE}")
        runbook = RUNBOOK_FILE.read_text(encoding="utf-8")

        compose_tag = MONGO_IMAGE_PATTERN.search(COMPOSE_FILES[0].read_text(encoding="utf-8"))
        self.assertIsNotNone(compose_tag)
        pinned_tag = compose_tag.group(1)

        self.assertIn(f"mongo:{pinned_tag}", runbook)
        self.assertIn(f"MongoDB {pinned_tag} LTS Target", runbook)
        self.assertNotIn("8.0.37", runbook)
        self.assertIn("6.0 -> 7.0 -> 8.0", runbook)
        self.assertIn('setFeatureCompatibilityVersion: "7.0"', runbook)
        self.assertIn('setFeatureCompatibilityVersion: "8.0"', runbook)


if __name__ == "__main__":
    unittest.main()
