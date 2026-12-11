#!/usr/bin/env python3
"""Verify that production code changes include test and documentation evidence."""

from __future__ import annotations

import argparse
import subprocess
import sys
from dataclasses import dataclass
from pathlib import PurePosixPath
from typing import Iterable


IGNORED_PARTS = {
    ".git",
    "target",
    "node_modules",
    "dist",
    "build",
    ".next",
    "coverage",
}

SOURCE_EXTENSIONS = {
    ".java",
    ".kt",
    ".js",
    ".jsx",
    ".ts",
    ".tsx",
    ".py",
    ".go",
    ".rs",
    ".sql",
    ".tf",
    ".yaml",
    ".yml",
    ".json",
}

DOC_EXTENSIONS = {".md", ".adoc", ".rst"}


@dataclass(frozen=True)
class EvidenceReport:
    changed_paths: tuple[str, ...]
    source_paths: tuple[str, ...]
    test_paths: tuple[str, ...]
    documentation_paths: tuple[str, ...]

    @property
    def needs_evidence(self) -> bool:
        return bool(self.source_paths)

    @property
    def has_test_evidence(self) -> bool:
        return bool(self.test_paths)

    @property
    def has_documentation_evidence(self) -> bool:
        return bool(self.documentation_paths)

    @property
    def is_valid(self) -> bool:
        if not self.needs_evidence:
            return True
        return self.has_test_evidence and self.has_documentation_evidence


def build_report(paths: Iterable[str]) -> EvidenceReport:
    normalized = tuple(sorted({normalize_path(path) for path in paths if normalize_path(path)}))
    included = tuple(path for path in normalized if not is_ignored(path))
    docs = tuple(path for path in included if is_documentation(path))
    tests = tuple(path for path in included if is_test(path))
    sources = tuple(
        path for path in included
        if is_source(path) and not is_documentation(path) and not is_test(path)
    )
    return EvidenceReport(
        changed_paths=included,
        source_paths=sources,
        test_paths=tests,
        documentation_paths=docs,
    )


def normalize_path(path: str) -> str:
    return path.strip().replace("\\", "/")


def is_ignored(path: str) -> bool:
    return any(part in IGNORED_PARTS for part in PurePosixPath(path).parts)


def is_documentation(path: str) -> bool:
    pure_path = PurePosixPath(path)
    suffix = pure_path.suffix.lower()
    return (
        path == "README.md"
        or path.startswith("docs/")
        or path.startswith(".github/")
        or suffix in DOC_EXTENSIONS
    )


def is_test(path: str) -> bool:
    pure_path = PurePosixPath(path)
    name = pure_path.name.lower()
    parts = {part.lower() for part in pure_path.parts}
    return (
        "test" in parts
        or "tests" in parts
        or "src/test" in path
        or name.startswith("test_")
        or name.endswith("_test.py")
        or ".test." in name
        or ".spec." in name
        or name.endswith("test.java")
        or name.endswith("tests.java")
    )


LOCKFILE_NAMES = {
    "package-lock.json",
    "npm-shrinkwrap.json",
    "yarn.lock",
    "pnpm-lock.yaml",
    "cargo.lock",
    "go.sum",
    "poetry.lock",
    "pipfile.lock",
    "composer.lock",
    "gemfile.lock",
}

DEPENDABOT_NAMES = {"dependabot[bot]", "dependabot"}
DEPENDABOT_MANIFEST_NAMES = {
    "package.json",
    "pom.xml",
    "build.gradle",
    "build.gradle.kts",
    "libs.versions.toml",
    "pyproject.toml",
    "go.mod",
    "cargo.toml",
}


def is_lockfile(path: str) -> bool:
    return PurePosixPath(path).name.lower() in LOCKFILE_NAMES


def is_compose(path: str) -> bool:
    name = PurePosixPath(path).name.lower()
    return name in {"compose.yaml", "compose.yml"} or name.startswith("docker-compose")


def is_dependabot_allowed_path(path: str) -> bool:
    normalized = normalize_path(path)
    if not normalized or is_ignored(normalized):
        return True
    pure = PurePosixPath(normalized)
    name = pure.name.lower()
    return (
        is_lockfile(normalized)
        or is_compose(normalized)
        or name in DEPENDABOT_MANIFEST_NAMES
        or name.startswith("requirements")
        or name.startswith("dockerfile")
        or normalized.startswith(".github/workflows/")
    )


def is_source(path: str) -> bool:
    if is_lockfile(path) or is_compose(path):
        return False
    return PurePosixPath(path).suffix.lower() in SOURCE_EXTENSIONS


def commits_are_dependabot(base_ref: str, head_ref: str) -> bool:
    result = subprocess.run(
        ["git", "log", "--format=%an%x09%ae", f"{base_ref}..{head_ref}"],
        check=False,
        text=True,
        stdout=subprocess.PIPE,
        stderr=subprocess.PIPE,
    )
    if result.returncode != 0:
        return False
    lines = [line for line in result.stdout.splitlines() if line.strip()]
    if not lines:
        return False
    for line in lines:
        name, _sep, email = line.partition("\t")
        if name not in DEPENDABOT_NAMES and "dependabot[bot]" not in email:
            return False
    return True


def changed_paths_from_git(base_ref: str, head_ref: str) -> tuple[str, ...]:
    result = subprocess.run(
        ["git", "diff", "--name-only", f"{base_ref}...{head_ref}"],
        check=True,
        text=True,
        stdout=subprocess.PIPE,
        stderr=subprocess.PIPE,
    )
    return tuple(line for line in result.stdout.splitlines() if line.strip())


def format_report(report: EvidenceReport) -> str:
    lines = [
        "Change evidence report:",
        f"- production source files: {len(report.source_paths)}",
        f"- test evidence files: {len(report.test_paths)}",
        f"- documentation evidence files: {len(report.documentation_paths)}",
    ]
    if report.is_valid:
        lines.append("Result: PASS")
    else:
        lines.append("Result: FAIL")
        if not report.has_test_evidence:
            lines.append("- Missing test evidence for production-source change.")
        if not report.has_documentation_evidence:
            lines.append("- Missing documentation evidence for production-source change.")
    return "\n".join(lines)


def parse_args(argv: list[str]) -> argparse.Namespace:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("paths", nargs="*", help="Changed paths to validate.")
    parser.add_argument("--base-ref", default="origin/master", help="Base git ref for diff mode.")
    parser.add_argument("--head-ref", default="HEAD", help="Head git ref for diff mode.")
    return parser.parse_args(argv)


def main(argv: list[str]) -> int:
    args = parse_args(argv)
    paths = tuple(args.paths) if args.paths else changed_paths_from_git(args.base_ref, args.head_ref)
    if (
        not args.paths
        and paths
        and all(is_dependabot_allowed_path(path) for path in paths)
        and commits_are_dependabot(args.base_ref, args.head_ref)
    ):
        print("Change evidence report:\n- automation author: dependabot[bot]\nResult: PASS")
        return 0
    report = build_report(paths)
    print(format_report(report))
    return 0 if report.is_valid else 1


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
