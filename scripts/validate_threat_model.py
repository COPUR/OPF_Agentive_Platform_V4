#!/usr/bin/env python3
"""Validate formal STRIDE threat model documentation and >= 0.86 JaCoCo gates across all Maven modules."""

from __future__ import annotations

import argparse
import dataclasses
import pathlib
import re

REQUIRED_MODULES = (
    "ai-patterns",
    "identity-access/party-data-service",
    "mediator-layer",
    "cognitive-layer",
    "anti-corruption-layer",
    "opf-nebras-java-sdk",
)
STRIDE_CATEGORIES = (
    "Spoofing",
    "Tampering",
    "Repudiation",
    "Information Disclosure",
    "Denial of Service",
    "Elevation of Privilege",
)
REQUIRED_BOUNDARIES = ("TB-1", "TB-2", "TB-3", "TB-4", "TB-5")
IGNORED_PARTS = {".git", "node_modules", "target", ".venv"}
SYMBOL_RE = re.compile(
    r"^[A-Z][A-Za-z0-9_]+(?:Test|Filter|Gate|Validator|Service|Adapter|Vault|Sanitizer|"
    r"Sandwich|Optimizer|Breaker|Policy|Port|Context|Profile|Listener|Orchestrator|Store|Scope|Config)$"
)
PATH_PREFIXES = ("infrastructure/", "scripts/", "docs/", ".github/", "opf-nebras-mcp-server/")


@dataclasses.dataclass(frozen=True)
class ThreatModelValidationResult:
    valid: bool
    module_count: int
    stride_category_count: int
    errors: tuple[str, ...]


def _collect_repo_stems(repo_root: pathlib.Path) -> set[str]:
    stems: set[str] = set()
    for path in repo_root.rglob("*"):
        if any(part in IGNORED_PARTS for part in path.parts):
            continue
        if path.is_file() and path.suffix in {".java", ".py", ".ts"}:
            stems.add(path.stem)
    return stems


def _validate_threat_references(repo_root: pathlib.Path, doc_text: str, errors: list[str]) -> None:
    stems = _collect_repo_stems(repo_root)
    seen: set[str] = set()
    for token in re.findall(r"`([^`\n]+)`", doc_text):
        cleaned = token.strip()
        if not cleaned or cleaned in seen:
            continue
        seen.add(cleaned)
        if cleaned.startswith(PATH_PREFIXES) or cleaned.endswith("/pom.xml"):
            if not (repo_root / cleaned).is_file():
                errors.append(f"threat model references missing file: {cleaned}")
        elif SYMBOL_RE.match(cleaned) and cleaned not in stems:
            errors.append(f"threat model references missing control/test symbol: {cleaned}")


def validate_repo(repo_root: pathlib.Path) -> ThreatModelValidationResult:
    errors: list[str] = []
    threat_doc = repo_root / "docs/security/stride-threat-model-v4.md"
    present_categories = 0

    if not threat_doc.is_file():
        errors.append(f"missing STRIDE threat model document: {threat_doc}")
    else:
        doc_text = threat_doc.read_text(encoding="utf-8")
        for category in STRIDE_CATEGORIES:
            if category in doc_text:
                present_categories += 1
            else:
                errors.append(f"threat model missing STRIDE category: {category}")
        for boundary in REQUIRED_BOUNDARIES:
            if boundary not in doc_text:
                errors.append(f"threat model missing trust boundary: {boundary}")
        _validate_threat_references(repo_root, doc_text, errors)

    verified_modules = 0
    for module in REQUIRED_MODULES:
        pom_path = repo_root / module / "pom.xml"
        if not pom_path.is_file():
            errors.append(f"missing module pom.xml and missing JaCoCo gate: {module}")
            continue
        pom_text = pom_path.read_text(encoding="utf-8")
        cov_m = re.search(r"<coverage\.minimum>\s*([0-9.]+)\s*</coverage\.minimum>", pom_text)
        has_check = "jacoco-maven-plugin" in pom_text and "<goal>check</goal>" in pom_text
        if not cov_m:
            errors.append(f"{module} missing <coverage.minimum> property")
        elif float(cov_m.group(1)) < 0.86:
            errors.append(f"{module} coverage.minimum {cov_m.group(1)} is below minimum 0.86")
        if not has_check:
            errors.append(f"{module} missing JaCoCo gate check execution")
        if cov_m and float(cov_m.group(1)) >= 0.86 and has_check:
            verified_modules += 1

    workflow = repo_root / ".github/workflows/opf-devsecops-v4.yml"
    if workflow.is_file():
        wf_text = workflow.read_text(encoding="utf-8")
        if not re.search(r"mvn\b[^\n]*\bverify\b", wf_text):
            errors.append("workflow must run mvn verify to enforce JaCoCo coverage gate")

    return ThreatModelValidationResult(
        valid=len(errors) == 0,
        module_count=verified_modules,
        stride_category_count=present_categories,
        errors=tuple(errors),
    )


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="Validate STRIDE threat model and JaCoCo module gates.")
    parser.add_argument("--repo-root", type=pathlib.Path, default=pathlib.Path("."))
    args = parser.parse_args(argv)
    res = validate_repo(args.repo_root)
    if not res.valid:
        for err in res.errors:
            print(f"[threat-model] FAIL: {err}")
        return 1
    print(f"[threat-model] PASS modules={res.module_count} stride={res.stride_category_count}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
