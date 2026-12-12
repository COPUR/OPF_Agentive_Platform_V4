#!/usr/bin/env python3
"""Validate that sandbox/identity manifests externalize passwords to env/Secrets and ship .env.example templates."""

from __future__ import annotations

import argparse
import dataclasses
import pathlib
import re

FORBIDDEN_PLAINTEXT_RE = re.compile(
    r"(?:POSTGRES_PASSWORD|POSTGRES_PWD|PGPASSWORD|KEYCLOAK_ADMIN_PASSWORD|MONGO_INITDB_ROOT_PASSWORD)\s*[:=]\s*['\"]?(?:opfpassword|password|admin)['\"]?(?:\s|$)",
    re.IGNORECASE | re.MULTILINE,
)
TARGET_FILES = (
    "infrastructure/sandbox/docker-compose.yml",
    "infrastructure/sandbox/init-embeddings.sh",
    "infrastructure/openshift/02-storage-ai.yaml",
    "infrastructure/openshift/03-temporal-kafka.yaml",
    "identity-access/docker-compose.yml",
)
ENV_EXAMPLES = {
    "infrastructure/sandbox/.env.example": (
        "POSTGRES_PASSWORD",
        "MONGO_INITDB_ROOT_PASSWORD",
        "KEYCLOAK_ADMIN_PASSWORD",
    ),
    "identity-access/.env.example": (
        "KEYCLOAK_ADMIN_PASSWORD",
        "MONGO_INITDB_ROOT_PASSWORD",
    ),
}


@dataclasses.dataclass(frozen=True)
class SecretsValidationResult:
    valid: bool
    checked_files: int
    errors: tuple[str, ...]


def validate_repo(repo_root: pathlib.Path) -> SecretsValidationResult:
    errors: list[str] = []
    checked = 0

    for rel in TARGET_FILES:
        path = repo_root / rel
        if not path.is_file():
            errors.append(f"missing target file: {rel}")
            continue
        checked += 1
        text = path.read_text(encoding="utf-8")
        if FORBIDDEN_PLAINTEXT_RE.search(text):
            errors.append(f"{rel} contains hardcoded plaintext password")
        if rel.endswith("docker-compose.yml") and ":?" not in text:
            errors.append(f"{rel} must enforce required env vars via ${{VAR:?...}} interpolation")
        if rel.startswith("infrastructure/openshift/") and "secretKeyRef" not in text:
            errors.append(f"{rel} must reference Kubernetes Secret via secretKeyRef")

    for rel, required_keys in ENV_EXAMPLES.items():
        path = repo_root / rel
        if not path.is_file():
            errors.append(f"missing env example template: {rel}")
            continue
        checked += 1
        text = path.read_text(encoding="utf-8")
        if FORBIDDEN_PLAINTEXT_RE.search(text):
            errors.append(f"{rel} contains insecure legacy password literal")
        for key in required_keys:
            if not re.search(rf"^{re.escape(key)}=\S+", text, re.MULTILINE):
                errors.append(f"{rel} missing non-empty template key {key}")

    return SecretsValidationResult(valid=len(errors) == 0, checked_files=checked, errors=tuple(errors))


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="Validate sandbox secret externalization and .env.example files.")
    parser.add_argument("--repo-root", type=pathlib.Path, default=pathlib.Path("."))
    args = parser.parse_args(argv)
    res = validate_repo(args.repo_root)
    if not res.valid:
        for err in res.errors:
            print(f"[sandbox-secrets] FAIL: {err}")
        return 1
    print(f"[sandbox-secrets] PASS files={res.checked_files}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
