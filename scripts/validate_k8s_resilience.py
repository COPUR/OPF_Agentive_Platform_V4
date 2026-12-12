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
    "cognitive-layer",
    "anti-corruption-layer",
    "ai-patterns",
    "kong-gateway",
)
REQUIRED_RUNBOOK_TOKENS = (
    "RTO",
    "RPO",
    "-XX:MaxRAMPercentage",
    "-XX:+HeapDumpOnOutOfMemoryError",
    "-XX:+ExitOnOutOfMemoryError",
    "virtual.enabled",
    "kong-gateway",
)


@dataclasses.dataclass(frozen=True)
class K8sResilienceResult:
    valid: bool
    pdb_count: int
    hpa_count: int
    netpol_count: int
    errors: tuple[str, ...]


def _extract_metadata_name(text: str) -> str:
    match = re.search(
        r"^metadata:\s*\n(?:\s+.*\n)*?\s+name:\s*(\S+)",
        text,
        flags=re.MULTILINE,
    )
    return match.group(1) if match else ""


def _parse_documents(raw_yaml: str) -> list[dict[str, str]]:
    docs: list[dict[str, str]] = []
    for chunk in re.split(r"^---\s*$", raw_yaml, flags=re.MULTILINE):
        text = chunk.strip()
        if not text:
            continue
        kind_m = re.search(r"^kind:\s*(\S+)", text, flags=re.MULTILINE)
        min_rep_m = re.search(r"^\s+minReplicas:\s*(\d+)", text, flags=re.MULTILINE)
        min_avail_m = re.search(r"^\s+minAvailable:\s*(\d+)", text, flags=re.MULTILINE)
        docs.append(
            {
                "kind": kind_m.group(1) if kind_m else "",
                "name": _extract_metadata_name(text),
                "minReplicas": min_rep_m.group(1) if min_rep_m else "",
                "minAvailable": min_avail_m.group(1) if min_avail_m else "",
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

    raw_manifest = manifest_path.read_text(encoding="utf-8")
    docs = _parse_documents(raw_manifest)
    pdbs = [d for d in docs if d["kind"] == "PodDisruptionBudget"]
    hpas = [d for d in docs if d["kind"] == "HorizontalPodAutoscaler"]
    netpols = [d for d in docs if d["kind"] == "NetworkPolicy"]

    for svc in REQUIRED_SERVICES:
        matching_pdb = [d for d in pdbs if d["name"] == f"{svc}-pdb"]
        if not matching_pdb:
            errors.append(f"missing PodDisruptionBudget for {svc}")
        elif not all(d["minAvailable"] and int(d["minAvailable"]) >= 1 for d in matching_pdb):
            errors.append(f"PDB for {svc} must set minAvailable >= 1")

        matching_hpa = [d for d in hpas if d["name"] == f"{svc}-hpa"]
        if not matching_hpa:
            errors.append(f"missing HorizontalPodAutoscaler for {svc}")
        else:
            for hpa in matching_hpa:
                if not hpa["minReplicas"] or int(hpa["minReplicas"]) < 2:
                    errors.append(f"HPA for {svc} must set minReplicas >= 2")
                if "behavior:" not in hpa["raw"] or "stabilizationWindowSeconds:" not in hpa["raw"]:
                    errors.append(f"HPA for {svc} must define behavior with stabilizationWindowSeconds")

        if not any(d["name"] == f"{svc}-netpol" for d in netpols):
            errors.append(f"missing NetworkPolicy for {svc}")

    deny_policies = [d for d in netpols if d["name"] == "default-deny-all"]
    if not deny_policies:
        errors.append("missing default-deny-all NetworkPolicy")
    else:
        deny_raw = deny_policies[0]["raw"]
        if "podSelector: {}" not in deny_raw or "- Ingress" not in deny_raw or "- Egress" not in deny_raw:
            errors.append("default-deny-all must set podSelector: {} and block both Ingress and Egress")

    dns_policies = [d for d in netpols if d["name"] == "allow-dns-egress"]
    if not dns_policies or "port: 53" not in dns_policies[0]["raw"]:
        errors.append("missing allow-dns-egress NetworkPolicy permitting DNS port 53")

    if "0.0.0.0/0" in raw_manifest or re.search(r"(?:from|to):\s*\[\s*\{\s*\}\s*\]", raw_manifest):
        errors.append("permissive allow-all 0.0.0.0/0 or [{}] selector found in NetworkPolicy")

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
    parser.add_argument("--repo-root", type=pathlib.Path, default=pathlib.Path("."))
    args = parser.parse_args(argv)
    res = validate_repo(args.repo_root)
    if not res.valid:
        for err in res.errors:
            print(f"[k8s-resilience] FAIL: {err}")
        return 1
    print(f"[k8s-resilience] PASS pdbs={res.pdb_count} hpas={res.hpa_count} netpols={res.netpol_count}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
