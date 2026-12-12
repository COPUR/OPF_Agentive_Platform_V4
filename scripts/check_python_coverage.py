#!/usr/bin/env python3
"""Stdlib line-coverage gate for Python scripts using unittest + trace."""

from __future__ import annotations

import argparse
import ast
import dataclasses
import pathlib
import sys
import trace
import unittest


@dataclasses.dataclass(frozen=True)
class FileCoverage:
    path: pathlib.Path
    executable: frozenset[int]
    covered: frozenset[int]

    @property
    def line_pct(self) -> float:
        if not self.executable:
            return 100.0
        return (len(self.covered) / len(self.executable)) * 100.0

    @property
    def uncovered(self) -> list[int]:
        return sorted(self.executable - self.covered)


@dataclasses.dataclass(frozen=True)
class CoverageSummary:
    passed: bool
    tests_run: int
    tests_ok: bool
    targets: tuple[FileCoverage, ...]


def _is_docstring_stmt(node: ast.stmt) -> bool:
    return (
        isinstance(node, ast.Expr)
        and isinstance(node.value, ast.Constant)
        and isinstance(node.value.value, str)
    )


def _collect_stmt_lines(stmts: list[ast.stmt], out: set[int]) -> None:
    for idx, stmt in enumerate(stmts):
        if idx == 0 and _is_docstring_stmt(stmt):
            continue
        out.add(stmt.lineno)
        for child_attr in ("body", "orelse", "finalbody"):
            child = getattr(stmt, child_attr, None)
            if isinstance(child, list):
                _collect_stmt_lines(child, out)
        handlers = getattr(stmt, "handlers", None)
        if isinstance(handlers, list):
            for handler in handlers:
                _collect_stmt_lines(handler.body, out)
        cases = getattr(stmt, "cases", None)
        if isinstance(cases, list):
            for case in cases:
                _collect_stmt_lines(case.body, out)


def executable_lines(path: pathlib.Path) -> set[int]:
    """Return executable statement line numbers in a Python source file."""
    source = path.read_text(encoding="utf-8")
    tree = ast.parse(source, filename=str(path))
    lines: set[int] = set()
    _collect_stmt_lines(tree.body, lines)
    return lines


def measure_unittest_coverage(
    test_dir: pathlib.Path,
    pattern: str,
    targets: list[pathlib.Path],
    min_pct: float,
) -> CoverageSummary:
    """Run unittest discovery under trace.Trace and enforce minimum line coverage."""
    resolved_targets = [target.resolve() for target in targets]
    str_dir = str(test_dir.resolve())
    added_sys_path = str_dir not in sys.path
    if added_sys_path:
        sys.path.insert(0, str_dir)

    loader = unittest.TestLoader()
    runner = unittest.TextTestRunner(verbosity=2)
    tracer = trace.Trace(count=True, trace=False)
    prev_trace = sys.gettrace()

    def _discover_and_run():
        suite = loader.discover(start_dir=str_dir, pattern=pattern, top_level_dir=str_dir)
        return runner.run(suite)

    try:
        result = tracer.runfunc(_discover_and_run)
    finally:
        sys.settrace(prev_trace)
        if added_sys_path and str_dir in sys.path:
            sys.path.remove(str_dir)

    counts = tracer.results().counts
    executed_by_file: dict[pathlib.Path, set[int]] = {t: set() for t in resolved_targets}
    for (filename, lineno), count in counts.items():
        if count <= 0:
            continue
        resolved = pathlib.Path(filename).resolve()
        if resolved in executed_by_file:
            executed_by_file[resolved].add(lineno)

    file_results: list[FileCoverage] = []
    all_ok = result.wasSuccessful()
    for target in resolved_targets:
        exec_set = executable_lines(target)
        cov_set = executed_by_file[target] & exec_set
        fc = FileCoverage(
            path=target,
            executable=frozenset(exec_set),
            covered=frozenset(cov_set),
        )
        file_results.append(fc)
        if fc.line_pct < min_pct:
            all_ok = False

    return CoverageSummary(
        passed=all_ok,
        tests_run=result.testsRun,
        tests_ok=result.wasSuccessful(),
        targets=tuple(file_results),
    )


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(
        description="Run Python unit tests and enforce line coverage threshold."
    )
    parser.add_argument("--test-dir", default="scripts", help="Directory containing test_*.py")
    parser.add_argument("--pattern", default="test_*.py", help="unittest discovery pattern")
    parser.add_argument(
        "--target",
        action="append",
        required=True,
        help="Target Python file to measure (repeatable)",
    )
    parser.add_argument(
        "--min-pct", type=float, default=85.0, help="Minimum line coverage percent"
    )
    args = parser.parse_args(argv)

    summary = measure_unittest_coverage(
        test_dir=pathlib.Path(args.test_dir),
        pattern=args.pattern,
        targets=[pathlib.Path(t) for t in args.target],
        min_pct=args.min_pct,
    )
    for fc in summary.targets:
        print(
            f"[coverage] {fc.path}: {len(fc.covered)}/{len(fc.executable)} "
            f"lines ({fc.line_pct:.2f}%), threshold={args.min_pct:.2f}%, "
            f"uncovered={fc.uncovered[:20]}"
        )
    return 0 if summary.passed else 1


if __name__ == "__main__":
    raise SystemExit(main())
