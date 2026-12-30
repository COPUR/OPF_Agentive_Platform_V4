#!/usr/bin/env python3
"""Validate OPF-79 Spring Boot 4.2 feature adoption invariants across all 5 Spring Boot services."""

from __future__ import annotations

import argparse
import dataclasses
import pathlib
import re
import sys

SPRING_BOOT_SERVICES: tuple[str, ...] = (
    "ai-patterns",
    "anti-corruption-layer",
    "cognitive-layer",
    "mediator-layer",
    "identity-access/party-data-service",
)
KAFKA_SERVICES: tuple[str, ...] = (
    "ai-patterns",
    "mediator-layer",
)
REPORT_REL = "docs/ci/spring-boot-4-2-diff-and-adoption-report-v4.md"
FEATURE_REL = "opf/24_spring_boot_4_2_feature_adoption.feature"


@dataclasses.dataclass(frozen=True)
class Sb42AdoptionResult:
    valid: bool
    services_checked: int
    errors: tuple[str, ...]


def validate_repo(repo_root: pathlib.Path) -> Sb42AdoptionResult:
    errors: list[str] = []
    checked = 0

    report = repo_root / REPORT_REL
    if not report.is_file():
        errors.append(f"{REPORT_REL}: missing diff and adoption report")
    else:
        rtext = report.read_text(encoding="utf-8", errors="replace")
        for tok in ("DOES NOT BLOCK", "**ADOPT**", "**NO_ADOPTION**", "OPF-79"):
            if tok not in rtext:
                errors.append(f"{REPORT_REL}: missing required token '{tok}'")

    feature = repo_root / FEATURE_REL
    if not feature.is_file():
        errors.append(f"{FEATURE_REL}: missing Gherkin feature file")
    else:
        ftext = feature.read_text(encoding="utf-8", errors="replace")
        scenarios = re.findall(r"^\s*Scenario:", ftext, flags=re.MULTILINE)
        if len(scenarios) != 13:
            errors.append(f"{FEATURE_REL}: expected 13 scenarios, found {len(scenarios)}")

    for svc in SPRING_BOOT_SERVICES:
        yml_path = repo_root / svc / "src" / "main" / "resources" / "application.yml"
        if not yml_path.is_file():
            errors.append(f"{svc}: missing application.yml")
            continue
        checked += 1
        text = yml_path.read_text(encoding="utf-8", errors="replace")

        if "forward-headers-strategy" in text:
            errors.append(f"{svc}/application.yml: forbidden legacy server.forward-headers-strategy")
        if not re.search(r"strategy:\s*framework\b", text):
            errors.append(f"{svc}/application.yml: missing server.request.header.forwarded.strategy: framework")
        if not re.search(r"use-prefix:\s*false\b", text):
            errors.append(f"{svc}/application.yml: missing server.request.header.forwarded.use-prefix: false")
        if not re.search(r"conventions:\s*open-telemetry\b", text):
            errors.append(f"{svc}/application.yml: missing management.observations.conventions: open-telemetry")
        if "OTEL_EXPORTER_OTLP_ENDPOINT" not in text:
            errors.append(f"{svc}/application.yml: missing management.opentelemetry.otlp.endpoint env placeholder")
        if "OTEL_EXPORTER_OTLP_COMPRESSION" not in text:
            errors.append(f"{svc}/application.yml: missing management.opentelemetry.otlp.compression env placeholder")
        if not re.search(r"fail:\s*(?:on-error|error)\b", text):
            errors.append(f"{svc}/application.yml: missing spring.properties.migrator.fail: on-error")

        if svc in KAFKA_SERVICES and not re.search(r"await-async-results-on-stop:\s*true\b", text):
            errors.append(f"{svc}/application.yml: missing spring.kafka.listener.await-async-results-on-stop: true")

    return Sb42AdoptionResult(valid=len(errors) == 0, services_checked=checked, errors=tuple(errors))


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="Validate OPF-79 Spring Boot 4.2 feature adoption.")
    parser.add_argument("--repo-root", type=pathlib.Path, default=pathlib.Path("."))
    args = parser.parse_args(argv)
    res = validate_repo(args.repo_root.resolve())
    if not res.valid:
        for err in res.errors:
            print(f"[sb42-adoption] FAIL: {err}", file=sys.stderr)
        return 1
    print(f"[sb42-adoption] PASS services={res.services_checked} scenarios=13")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
