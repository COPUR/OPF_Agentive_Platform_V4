import pathlib
import tempfile
import unittest

import sys

sys.path.insert(0, str(pathlib.Path(__file__).resolve().parent))
import check_python_coverage


class CheckPythonCoverageTest(unittest.TestCase):
    def test_executable_lines_excludes_comments_blank_and_docstrings(self):
        with tempfile.TemporaryDirectory() as tmp:
            src = pathlib.Path(tmp) / "sample.py"
            src.write_text(
                '"""Module doc."""\n'
                "# comment\n"
                "\n"
                "def add(a, b):\n"
                '    """Fn doc."""\n'
                "    return a + b\n",
                encoding="utf-8",
            )
            lines = check_python_coverage.executable_lines(src)
            self.assertEqual(lines, {4, 6})

    def test_evaluate_module_passes_and_fails_threshold(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = pathlib.Path(tmp)
            mod = root / "calc.py"
            mod.write_text(
                "def double(x):\n"
                "    return x * 2\n"
                "\n"
                "def unused(x):\n"
                "    if x > 0:\n"
                "        return x + 1\n"
                "    return x - 1\n",
                encoding="utf-8",
            )
            test_file = root / "test_calc.py"
            test_file.write_text(
                "import unittest\n"
                "import calc\n"
                "class CalcTest(unittest.TestCase):\n"
                "    def test_double(self):\n"
                "        self.assertEqual(calc.double(3), 6)\n",
                encoding="utf-8",
            )
            res = check_python_coverage.measure_unittest_coverage(
                test_dir=root,
                pattern="test_calc.py",
                targets=[mod],
                min_pct=85.0,
            )
            self.assertFalse(res.passed)
            self.assertLess(res.targets[0].line_pct, 85.0)

            rc_fail = check_python_coverage.main(
                [
                    "--test-dir",
                    str(root),
                    "--pattern",
                    "test_calc.py",
                    "--target",
                    str(mod),
                    "--min-pct",
                    "85",
                ]
            )
            self.assertEqual(rc_fail, 1)

            sys.modules.pop("calc", None)
            sys.modules.pop("test_calc", None)
            rc_pass = check_python_coverage.main(
                [
                    "--test-dir",
                    str(root),
                    "--pattern",
                    "test_calc.py",
                    "--target",
                    str(mod),
                    "--min-pct",
                    "45",
                ]
            )
            self.assertEqual(rc_pass, 0)


if __name__ == "__main__":
    unittest.main()
