#!/usr/bin/env python3
"""Validate Terraform cluster naming/type consistency and Zookeeper-less Kafka KRaft manifests."""

from __future__ import annotations

import argparse
import dataclasses
import pathlib
import re


@dataclasses.dataclass(frozen=True)
class InfraValidationResult:
    valid: bool
    checks_passed: int
    errors: tuple[str, ...]


def validate_repo(repo_root: pathlib.Path) -> InfraValidationResult:
    errors: list[str] = []
    checks = 0

    tf_path = repo_root / "infrastructure/terraform/main.tf"
    if not tf_path.is_file():
        errors.append(f"missing Terraform manifest: {tf_path}")
    else:
        tf_text = tf_path.read_text(encoding="utf-8")
        if re.search(r"rosa_cluster|opf-rosa-cluster|rosa-cluster-role|rosa-node-role", tf_text):
            errors.append("Terraform aws_eks_cluster still uses mismatched rosa naming")
        if 'resource "aws_eks_cluster" "eks_cluster"' not in tf_text or 'name     = "opf-eks-cluster"' not in tf_text:
            errors.append("Terraform missing consistent aws_eks_cluster eks_cluster / opf-eks-cluster resource")
        else:
            checks += 1

    for rel in ("infrastructure/sandbox/docker-compose.yml", "infrastructure/openshift/03-temporal-kafka.yaml"):
        manifest_path = repo_root / rel
        if not manifest_path.is_file():
            errors.append(f"missing Kafka manifest: {manifest_path}")
            continue
        text = manifest_path.read_text(encoding="utf-8")
        has_zk = bool(re.search(r"cp-zookeeper|KAFKA_ZOOKEEPER_CONNECT|^\s*zookeeper\s*:", text, re.IGNORECASE | re.MULTILINE))
        if has_zk:
            errors.append(f"{rel} still references Zookeeper")
        for required in ("KAFKA_PROCESS_ROLES", "KAFKA_NODE_ID", "KAFKA_CONTROLLER_QUORUM_VOTERS", "KAFKA_CONTROLLER_LISTENER_NAMES"):
            if required not in text:
                errors.append(f"{rel} missing KRaft property {required}")
        if not has_zk and all(
            k in text for k in ("KAFKA_PROCESS_ROLES", "KAFKA_NODE_ID", "KAFKA_CONTROLLER_QUORUM_VOTERS", "KAFKA_CONTROLLER_LISTENER_NAMES")
        ):
            checks += 1

    return InfraValidationResult(valid=len(errors) == 0, checks_passed=checks, errors=tuple(errors))


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="Validate EKS Terraform naming and KRaft Kafka configuration.")
    parser.add_argument("--repo-root", type=pathlib.Path, default=pathlib.Path("."))
    args = parser.parse_args(argv)
    res = validate_repo(args.repo_root)
    if not res.valid:
        for err in res.errors:
            print(f"[infra-eks-kraft] FAIL: {err}")
        return 1
    print(f"[infra-eks-kraft] PASS checks={res.checks_passed}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
