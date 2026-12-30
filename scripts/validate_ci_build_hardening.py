#!/usr/bin/env python3
"""Validate CI workflow hardening (SHA-pinned actions, Maven cache, free runners) and maven-enforcer rules."""

from __future__ import annotations

import argparse
import dataclasses
import pathlib
import re
import xml.etree.ElementTree as ET

ALL_JAVA_MODULES: tuple[str, ...] = (
    "ai-patterns",
    "cognitive-layer",
    "mediator-layer",
    "anti-corruption-layer",
    "identity-access/party-data-service",
    "opf-nebras-java-sdk",
)
REQUIRED_BANNED_DEPS: tuple[str, ...] = (
    "javax.servlet:*",
    "javax.persistence:*",
    "javax.validation:*",
    "org.springframework.retry:*",
    "org.springframework.boot:spring-boot-starter-web",
)
ALLOWED_FREE_RUNNERS = frozenset({
    "ubuntu-latest",
    "copur-free",
    "${{ github.event.repository.private && fromJSON('[\"self-hosted\",\"linux\",\"copur-free\"]') || 'ubuntu-latest' }}",
})
SHA_PINNED_USES_RE = re.compile(
    r"^[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+(?:/[A-Za-z0-9_.-]+)*@[0-9a-f]{40}(?:\s+#.*)?$"
)
USES_LINE_RE = re.compile(r"^\s*(?:-\s*)?uses:\s*(.+?)\s*$")
RUNS_ON_RE = re.compile(r"^\s*runs-on:\s*([^#]+)")


@dataclasses.dataclass(frozen=True)
class CiHardeningResult:
    valid: bool
    workflows_checked: int
    actions_checked: int
    poms_checked: int
    errors: tuple[str, ...]


def _strip_ns(tag: str) -> str:
    return tag.rsplit("}", 1)[-1]


def _validate_workflows(repo_root: pathlib.Path, errors: list[str]) -> tuple[int, int]:
    wf_dir = repo_root / ".github" / "workflows"
    if not wf_dir.is_dir():
        errors.append(".github/workflows: missing workflows directory")
        return 0, 0

    wf_files = sorted(list(wf_dir.glob("*.yml")) + list(wf_dir.glob("*.yaml")))
    if not wf_files:
        errors.append(".github/workflows: no workflow files found")
        return 0, 0

    actions_checked = 0
    for wf in wf_files:
        rel = wf.relative_to(repo_root).as_posix()
        text = wf.read_text(encoding="utf-8")
        for idx, line in enumerate(text.splitlines(), start=1):
            uses_m = USES_LINE_RE.match(line)
            if uses_m:
                actions_checked += 1
                ref = uses_m.group(1).strip().strip("\"'")
                if not SHA_PINNED_USES_RE.match(ref):
                    errors.append(f"{rel}:{idx}: action must be pinned to 40-char commit SHA, got '{ref}'")
            runs_m = RUNS_ON_RE.match(line)
            if runs_m:
                raw_runner = runs_m.group(1).strip()
                if raw_runner.startswith("[") and raw_runner.endswith("]"):
                    labels = [p.strip().strip("\"'") for p in raw_runner[1:-1].split(",") if p.strip()]
                    allowed = any(lbl in ALLOWED_FREE_RUNNERS for lbl in labels)
                else:
                    allowed = raw_runner.strip("\"'") in ALLOWED_FREE_RUNNERS
                if not allowed:
                    errors.append(
                        f"{rel}:{idx}: runner '{raw_runner.strip('\"\'')}' is not in free-only allowlist {sorted(ALLOWED_FREE_RUNNERS)}"
                    )

    main_wf = wf_dir / "opf-devsecops-v4.yml"
    if not main_wf.is_file():
        errors.append(".github/workflows/opf-devsecops-v4.yml: missing main CI workflow")
    else:
        main_text = main_wf.read_text(encoding="utf-8")
        if "actions/cache@" not in main_text or "~/.m2/repository" not in main_text or "restore-keys:" not in main_text:
            errors.append(
                ".github/workflows/opf-devsecops-v4.yml: java-tdd must configure actions/cache for ~/.m2/repository with restore-keys"
            )

    return len(wf_files), actions_checked


def _validate_pom_enforcer(repo_root: pathlib.Path, mod: str, errors: list[str]) -> None:
    pom_path = repo_root / mod / "pom.xml"
    if not pom_path.is_file():
        errors.append(f"{mod}: missing pom.xml")
        return
    try:
        root = ET.fromstring(pom_path.read_text(encoding="utf-8"))
    except ET.ParseError as exc:
        errors.append(f"{mod}/pom.xml: invalid XML ({exc})")
        return

    enforcer_plugins = [
        p
        for p in root.iter()
        if _strip_ns(p.tag) == "plugin"
        and any(_strip_ns(c.tag) == "artifactId" and (c.text or "").strip() == "maven-enforcer-plugin" for c in p)
    ]
    if not enforcer_plugins:
        errors.append(f"{mod}/pom.xml: missing maven-enforcer-plugin")
        return

    plugin = enforcer_plugins[0]
    goals = [(g.text or "").strip() for g in plugin.iter() if _strip_ns(g.tag) == "goal"]
    if "enforce" not in goals:
        errors.append(f"{mod}/pom.xml: maven-enforcer-plugin missing <goal>enforce</goal>")

    java_vers = [
        (el.text or "").strip()
        for rjv in plugin.iter()
        if _strip_ns(rjv.tag) == "requireJavaVersion"
        for el in rjv
        if _strip_ns(el.tag) == "version"
    ]
    if "[25,)" not in java_vers:
        errors.append(f"{mod}/pom.xml: maven-enforcer requireJavaVersion must enforce [25,)")

    excludes = {
        (ex.text or "").strip()
        for bd in plugin.iter()
        if _strip_ns(bd.tag) == "bannedDependencies"
        for ex in bd.iter()
        if _strip_ns(ex.tag) == "exclude"
    }
    for req in REQUIRED_BANNED_DEPS:
        if req not in excludes:
            errors.append(f"{mod}/pom.xml: maven-enforcer bannedDependencies missing '{req}'")


def validate_repo(repo_root: pathlib.Path) -> CiHardeningResult:
    errors: list[str] = []
    wf_count, action_count = _validate_workflows(repo_root, errors)
    for mod in ALL_JAVA_MODULES:
        _validate_pom_enforcer(repo_root, mod, errors)
    return CiHardeningResult(
        valid=len(errors) == 0,
        workflows_checked=wf_count,
        actions_checked=action_count,
        poms_checked=len(ALL_JAVA_MODULES),
        errors=tuple(errors),
    )


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="Validate CI build hardening (SHA pinning, Maven cache, enforcer).")
    parser.add_argument("--repo-root", type=pathlib.Path, default=pathlib.Path("."))
    args = parser.parse_args(argv)
    res = validate_repo(args.repo_root)
    if not res.valid:
        for err in res.errors:
            print(f"[ci-hardening] FAIL: {err}")
        return 1
    print(
        f"[ci-hardening] PASS workflows={res.workflows_checked} "
        f"actions={res.actions_checked} poms={res.poms_checked}"
    )
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
