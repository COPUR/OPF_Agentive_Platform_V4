import pathlib
import sys
import tempfile
import unittest

sys.path.insert(0, str(pathlib.Path(__file__).resolve().parent))
import validate_sb42_feature_adoption


class ValidateSb42FeatureAdoptionTest(unittest.TestCase):
    def test_repo_satisfies_all_sb42_adopted_features_and_13_scenarios(self):
        repo_root = pathlib.Path(__file__).resolve().parent.parent
        res = validate_sb42_feature_adoption.validate_repo(repo_root)
        self.assertTrue(res.valid, msg="\n".join(res.errors))
        self.assertEqual(res.services_checked, 5)
        self.assertEqual(validate_sb42_feature_adoption.main(["--repo-root", str(repo_root)]), 0)

    def test_fails_closed_on_missing_or_legacy_properties(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = pathlib.Path(tmp)
            res = validate_sb42_feature_adoption.validate_repo(root)
            self.assertFalse(res.valid)
            self.assertEqual(validate_sb42_feature_adoption.main(["--repo-root", str(root)]), 1)


if __name__ == "__main__":
    unittest.main()
