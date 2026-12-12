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


@dataclasses.dataclass(frozen=True)
class ThreatModelValidationResult:
    valid: bool
    module_count: int
    stride_category_count: int
    errors: tuple[str, ...]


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
