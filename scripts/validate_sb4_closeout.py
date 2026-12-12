#!/usr/bin/env python3
"""Validate OPF-18.14 Spring Boot 4 & Java 25 LTS close-out docs and rollback runbook invariants."""

from __future__ import annotations

import argparse
import dataclasses
import pathlib
import sys

RUNBOOK_REL = "docs/runbooks/spring-boot-4-rollback-runbook-v4.md"
TECH_ARCH_REL = "docs/technology_architecture_v4.md"
TODO_REL = "TODO.md"

REQUIRED_RUNBOOK_TOKENS: tuple[str, ...] = (
    "pre-sb4",
    "2a487587",
    "cca66cf3",
    "Spring Boot",
    "4.1.3",
    "Java 25",
    "git revert",
    "mvn verify",
)

REQUIRED_TECH_ARCH_TOKENS: tuple[str, ...] = (
    "OPF-18.14",
    "spring-boot-4-rollback-runbook-v4.md",
    "pre-sb4",
    "4.1.3",
    "Java 25",
)

FORBIDDEN_TECH_ARCH_TOKENS: tuple[str, ...] = (
    "--release 26",
)


@dataclasses.dataclass(frozen=True)
class Sb4CloseoutResult:
    valid: bool
    checked_files: int
    errors: tuple[str, ...]


def validate_repo(repo_root: pathlib.Path) -> Sb4CloseoutResult:
    errors: list[str] = []
    checked = 0

    runbook = repo_root / RUNBOOK_REL
    if not runbook.is_file():
        errors.append(f"{RUNBOOK_REL}: missing rollback runbook")
    else:
        checked += 1
        text = runbook.read_text(encoding="utf-8", errors="replace")
        for token in REQUIRED_RUNBOOK_TOKENS:
            if token not in text:
                errors.append(f"{RUNBOOK_REL}: missing required close-out token '{token}'")

    tech_arch = repo_root / TECH_ARCH_REL
    if not tech_arch.is_file():
        errors.append(f"{TECH_ARCH_REL}: missing technology architecture doc")
    else:
        checked += 1
        text = tech_arch.read_text(encoding="utf-8", errors="replace")
        for token in REQUIRED_TECH_ARCH_TOKENS:
            if token not in text:
                errors.append(f"{TECH_ARCH_REL}: missing required close-out token '{token}'")
        for forbidden in FORBIDDEN_TECH_ARCH_TOKENS:
            if forbidden in text:
                errors.append(f"{TECH_ARCH_REL}: contains forbidden stale token '{forbidden}'")

    todo = repo_root / TODO_REL
    if not todo.is_file():
        errors.append(f"{TODO_REL}: missing TODO.md")
    else:
        checked += 1
        text = todo.read_text(encoding="utf-8", errors="replace")
        has_done_us014 = any(
            line.strip().startswith("- [x]") and "OPF4-US-014" in line
            for line in text.splitlines()
        )
        if not has_done_us014:
            errors.append(f"{TODO_REL}: missing completed '- [x] ... OPF4-US-014' entry")
        if "OPF-18.14" not in text or "spring-boot-4-rollback-runbook-v4.md" not in text:
            errors.append(f"{TODO_REL}: must reference OPF-18.14 and spring-boot-4-rollback-runbook-v4.md")

    return Sb4CloseoutResult(
        valid=len(errors) == 0,
        checked_files=checked,
        errors=tuple(errors),
    )


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="Validate OPF-18.14 Spring Boot 4 close-out invariants.")
    parser.add_argument("--repo-root", type=pathlib.Path, default=pathlib.Path("."))
    args = parser.parse_args(argv)
    res = validate_repo(args.repo_root.resolve())
    if not res.valid:
        for err in res.errors:
            print(f"ERROR: {err}", file=sys.stderr)
        return 1
    print(f"validate_sb4_closeout: OK ({res.checked_files} files verified)")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
