#!/usr/bin/env python3
"""Stdlib validator for OpenShift/K8s PDB/HPA/NetworkPolicy manifests and DR/BCP + JVM runbook."""

from __future__ import annotations

import argparse
import dataclasses
import pathlib
import re

REQUIRED_SERVICES = (
    "party-data-service",
    "mediator-layer",
    "anti-corruption-layer",
    "ai-patterns",
)
REQUIRED_RUNBOOK_TOKENS = (
    "RTO",
    "RPO",
    "-XX:MaxRAMPercentage",
    "-XX:+ExitOnOutOfMemoryError",
    "virtual.enabled",
)


@dataclasses.dataclass(frozen=True)
class K8sResilienceResult:
    valid: bool
    pdb_count: int
    hpa_count: int
    netpol_count: int
    errors: tuple[str, ...]


def _parse_documents(raw_yaml: str) -> list[dict[str, str]]:
    docs: list[dict[str, str]] = []
    for chunk in re.split(r"^---\s*$", raw_yaml, flags=re.MULTILINE):
        text = chunk.strip()
        if not text:
            continue
        kind_m = re.search(r"^kind:\s*(\S+)", text, flags=re.MULTILINE)
        name_m = re.search(r"^\s+name:\s*(\S+)", text, flags=re.MULTILINE)
        min_rep_m = re.search(r"^\s+minReplicas:\s*(\d+)", text, flags=re.MULTILINE)
        docs.append(
            {
                "kind": kind_m.group(1) if kind_m else "",
                "name": name_m.group(1) if name_m else "",
                "minReplicas": min_rep_m.group(1) if min_rep_m else "",
                "raw": text,
            }
        )
    return docs


def validate_repo(repo_root: pathlib.Path) -> K8sResilienceResult:
    errors: list[str] = []
    manifest_path = repo_root / "infrastructure/openshift/06-pdb-hpa-netpol.yaml"
    runbook_path = repo_root / "docs/runbooks/dr-bcp-and-jvm-sizing-v4.md"

    if not manifest_path.is_file():
        return K8sResilienceResult(False, 0, 0, 0, (f"missing manifest: {manifest_path}",))

    docs = _parse_documents(manifest_path.read_text(encoding="utf-8"))
    pdbs = [d for d in docs if d["kind"] == "PodDisruptionBudget"]
    hpas = [d for d in docs if d["kind"] == "HorizontalPodAutoscaler"]
    netpols = [d for d in docs if d["kind"] == "NetworkPolicy"]

    for svc in REQUIRED_SERVICES:
        if not any(d["name"] == f"{svc}-pdb" for d in pdbs):
            errors.append(f"missing PodDisruptionBudget for {svc}")
        matching_hpa = [d for d in hpas if d["name"] == f"{svc}-hpa"]
        if not matching_hpa:
            errors.append(f"missing HorizontalPodAutoscaler for {svc}")
        elif not matching_hpa[0]["minReplicas"] or int(matching_hpa[0]["minReplicas"]) < 2:
            errors.append(f"HPA for {svc} must set minReplicas >= 2")
        if not any(d["name"] == f"{svc}-netpol" for d in netpols):
            errors.append(f"missing NetworkPolicy for {svc}")

    if not any(d["name"] == "default-deny-all" for d in netpols):
        errors.append("missing default-deny-all NetworkPolicy")

    if not runbook_path.is_file():
        errors.append(f"missing DR/BCP & JVM runbook: {runbook_path}")
    else:
        runbook = runbook_path.read_text(encoding="utf-8")
        for token in REQUIRED_RUNBOOK_TOKENS:
            if token not in runbook:
                errors.append(f"runbook missing required section/flag: {token}")

    return K8sResilienceResult(
        valid=len(errors) == 0,
        pdb_count=len(pdbs),
        hpa_count=len(hpas),
        netpol_count=len(netpols),
        errors=tuple(errors),
    )


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="Validate K8s/OpenShift resilience manifests.")
    parser.add_argument("--repo-root", default=".", help="Repository root path")
    args = parser.parse_args(argv)
    res = validate_repo(pathlib.Path(args.repo_root))
    if res.valid:
        print(
            f"[k8s-resilience] PASS pdbs={res.pdb_count} hpas={res.hpa_count} "
            f"netpols={res.netpol_count}"
        )
        return 0
    print("[k8s-resilience] FAIL:")
    for err in res.errors:
        print(f"  - {err}")
    return 1


if __name__ == "__main__":
    raise SystemExit(main())
