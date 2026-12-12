#!/usr/bin/env python3
"""Validate inter-module POM/package boundaries and hexagonal architecture isolation across all 6 OPF Java modules."""

from __future__ import annotations

import argparse
import dataclasses
import pathlib
import re
import xml.etree.ElementTree as ET

MODULE_PACKAGES: dict[str, str] = {
    "ai-patterns": "com.xbank.opf.patterns",
    "cognitive-layer": "com.xbank.opf.cognitive",
    "mediator-layer": "com.xbank.opf.mediator",
    "anti-corruption-layer": "com.xbank.opf.acl",
    "identity-access/party-data-service": "com.xbank.opf.party",
    "opf-nebras-java-sdk": "com.xbank.opf.sdk",
}
MODULE_ARTIFACTS: dict[str, str] = {
    "ai-patterns": "ai-patterns",
    "cognitive-layer": "cognitive-layer",
    "mediator-layer": "mediator-layer",
    "anti-corruption-layer": "anti-corruption-layer",
    "identity-access/party-data-service": "party-data-service",
    "opf-nebras-java-sdk": "opf-nebras-java-sdk",
}
ALLOWED_MODULE_DEPENDENCIES: dict[str, tuple[str, ...]] = {mod: () for mod in MODULE_PACKAGES}

BASELINE_HEXAGONAL_EXCEPTIONS: frozenset[tuple[str, str]] = frozenset({
    (
        "cognitive-layer/src/main/java/com/xbank/opf/cognitive/application/HarnessOrchestrator.java",
        "com.xbank.opf.cognitive.adapter.out.llm.LlmClient",
    ),
    (
        "anti-corruption-layer/src/main/java/com/xbank/opf/acl/application/service/ProviderAccountQueryService.java",
        "com.xbank.opf.acl.infrastructure.config.AclResilienceProperties",
    ),
    (
        "anti-corruption-layer/src/main/java/com/xbank/opf/acl/domain/model/AclEvidenceEvent.java",
        "com.xbank.opf.acl.application.port.in.ProviderAccountQueryCommand",
    ),
    (
        "anti-corruption-layer/src/main/java/com/xbank/opf/acl/domain/model/AclEvidenceEvent.java",
        "com.xbank.opf.acl.application.port.in.ProviderPaymentCommand",
    ),
    (
        "anti-corruption-layer/src/main/java/com/xbank/opf/acl/domain/port/out/BaaSProviderAccountPort.java",
        "com.xbank.opf.acl.application.port.in.ProviderAccountQueryCommand",
    ),
    (
        "anti-corruption-layer/src/main/java/com/xbank/opf/acl/domain/port/out/BaaSProviderPaymentPort.java",
        "com.xbank.opf.acl.application.port.in.ProviderPaymentCommand",
    ),
    (
        "anti-corruption-layer/src/main/java/com/xbank/opf/acl/domain/port/out/BaaSProviderEntitlementPort.java",
        "com.xbank.opf.acl.application.port.in.ProviderEntitlementCommand",
    ),
    (
        "anti-corruption-layer/src/main/java/com/xbank/opf/acl/domain/port/out/BaaSProviderLoanPort.java",
        "com.xbank.opf.acl.application.port.in.ProviderLoanCommand",
    ),
    (
        "anti-corruption-layer/src/main/java/com/xbank/opf/acl/domain/port/out/BaaSProviderRiskPort.java",
        "com.xbank.opf.acl.application.port.in.ProviderRiskCommand",
    ),
})

FORBIDDEN_DOMAIN_FRAMEWORK_RE = re.compile(
    r"org\.springframework|jakarta\.persistence|javax\.persistence|io\.temporal|org\.apache\.kafka|reactor\."
)


@dataclasses.dataclass(frozen=True)
class BoundaryValidationResult:
    valid: bool
    modules_checked: int
    cross_module_violations: int
    new_hexagonal_violations: int
    baseline_exceptions_found: int
    errors: tuple[str, ...]


def _strip_ns(tag: str) -> str:
    return tag.rsplit("}", 1)[-1]


def _check_pom_dependencies(repo_root: pathlib.Path, mod: str, allowed_artifacts: set[str], errors: list[str]) -> int:
    pom_path = repo_root / mod / "pom.xml"
    if not pom_path.is_file():
        errors.append(f"{mod}: missing pom.xml")
        return 1
    root = ET.fromstring(pom_path.read_text(encoding="utf-8"))
    violations = 0
    internal_artifacts = set(MODULE_ARTIFACTS.values())
    own_artifact = MODULE_ARTIFACTS[mod]
    for dep in root.iter():
        if _strip_ns(dep.tag) != "dependency":
            continue
        gid = aid = ""
        for child in dep:
            name = _strip_ns(child.tag)
            if name == "groupId" and child.text:
                gid = child.text.strip()
            elif name == "artifactId" and child.text:
                aid = child.text.strip()
        if gid.startswith("com.xbank.opf") and aid in internal_artifacts and aid != own_artifact and aid not in allowed_artifacts:
            errors.append(f"{mod}/pom.xml: forbidden POM cross-module dependency {gid}:{aid}")
            violations += 1
    return violations


def validate_repo(repo_root: pathlib.Path) -> BoundaryValidationResult:
    errors: list[str] = []
    cross_violations = 0
    hex_violations = 0
    baseline_hits = 0

    for mod, own_pkg in MODULE_PACKAGES.items():
        allowed_deps = set(ALLOWED_MODULE_DEPENDENCIES.get(mod, ()))
        cross_violations += _check_pom_dependencies(repo_root, mod, allowed_deps, errors)
        src_root = repo_root / mod / "src/main/java"
        if not src_root.is_dir():
            continue
        for java_file in sorted(src_root.rglob("*.java")):
            rel = java_file.relative_to(repo_root).as_posix()
            text = java_file.read_text(encoding="utf-8")
            imports = re.findall(r"^\s*import\s+(?:static\s+)?([^;]+);", text, re.MULTILINE)
            for imp in imports:
                for other_mod, other_pkg in MODULE_PACKAGES.items():
                    if other_mod != mod and other_mod not in allowed_deps and imp.startswith(other_pkg + "."):
                        errors.append(f"{rel}: forbidden cross-module import {imp} (owned by {other_mod})")
                        cross_violations += 1
                is_domain_leak = "/domain/" in rel and (
                    ".adapter." in imp or ".infrastructure." in imp or ".application." in imp or bool(FORBIDDEN_DOMAIN_FRAMEWORK_RE.search(imp))
                )
                is_app_leak = "/application/" in rel and (".adapter." in imp or ".infrastructure." in imp)
                if is_domain_leak or is_app_leak:
                    if (rel, imp) in BASELINE_HEXAGONAL_EXCEPTIONS:
                        baseline_hits += 1
                    else:
                        errors.append(f"{rel}: forbidden domain/application leak import {imp}")
                        hex_violations += 1

    return BoundaryValidationResult(
        valid=len(errors) == 0,
        modules_checked=len(MODULE_PACKAGES),
        cross_module_violations=cross_violations,
        new_hexagonal_violations=hex_violations,
        baseline_exceptions_found=baseline_hits,
        errors=tuple(errors),
    )


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="Validate inter-module and hexagonal architecture boundaries.")
    parser.add_argument("--repo-root", type=pathlib.Path, default=pathlib.Path("."))
    args = parser.parse_args(argv)
    res = validate_repo(args.repo_root)
    if not res.valid:
        for err in res.errors:
            print(f"[module-boundaries] FAIL: {err}")
        return 1
    print(
        f"[module-boundaries] PASS modules={res.modules_checked} cross_violations={res.cross_module_violations} "
        f"new_hex_violations={res.new_hexagonal_violations} baseline_debt={res.baseline_exceptions_found}"
    )
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
