#!/usr/bin/env python3
"""Validate OPF-61 (OPF-18.13) Java 25 LTS multi-stage Dockerfiles, .dockerignore files, and compose overlay."""

from __future__ import annotations

import argparse
import dataclasses
import pathlib
import re
import sys

JAVA_SERVICES: tuple[str, ...] = (
    "ai-patterns",
    "cognitive-layer",
    "mediator-layer",
    "anti-corruption-layer",
    "identity-access/party-data-service",
)
COMPOSE_SERVICE_NAMES: tuple[str, ...] = (
    "ai-patterns",
    "cognitive-layer",
    "mediator-layer",
    "anti-corruption-layer",
    "party-data-service",
)
COMPOSE_REL = "infrastructure/sandbox/docker-compose.java-services.yml"
ENV_EXAMPLE_REL = "infrastructure/sandbox/.env.example"
REQUIRED_DOCKERIGNORE_ENTRIES: tuple[str, ...] = (".git", "target", ".env", "*.key", "*.pem")
REQUIRED_ENV_PORT_KEYS: tuple[str, ...] = (
    "PARTY_DATA_HOST_PORT",
    "MEDIATOR_HOST_PORT",
    "ACL_HOST_PORT",
    "AI_PATTERNS_HOST_PORT",
    "COGNITIVE_HOST_PORT",
)

FROM_RE = re.compile(r"^\s*FROM\s+(?:--platform=\S+\s+)?(\S+)(?:\s+AS\s+\S+)?\s*$", re.IGNORECASE)
SHA256_RE = re.compile(r"@sha256:[0-9a-f]{64}$")
JAVA25_RE = re.compile(r"(?::25(?:[-@]|$)|-25(?:-|$))")
USER_RE = re.compile(r"^\s*USER\s+(\S+)\s*$", re.IGNORECASE)
SIGTERM_RE = re.compile(r"^\s*STOPSIGNAL\s+SIGTERM\s*$", re.IGNORECASE)
HEALTHCHECK_RE = re.compile(r"^\s*HEALTHCHECK\s+(?!NONE\b).+", re.IGNORECASE)
RUNTIME_CMD_RE = re.compile(r"^\s*(?:ENTRYPOINT|CMD)\s+(.+)$", re.IGNORECASE)
BUILD_TOOL_RE = re.compile(r"\b(?:mvn|gradle|npm\s+install|pip\s+install)\b", re.IGNORECASE)
SECRET_RE = re.compile(
    r"^\s*(?:ENV|ARG)\s+[A-Z0-9_]*(?:SECRET|PASSWORD|PASSWD|TOKEN|API_KEY|PRIVATE_KEY)[A-Z0-9_]*\s*[=\s]\s*[^\s$#]+",
    re.IGNORECASE,
)


@dataclasses.dataclass(frozen=True)
class JavaDockerfileValidationResult:
    valid: bool
    services_checked: int
    dockerignores_checked: int
    errors: tuple[str, ...]


def _validate_dockerignore(path: pathlib.Path, label: str, errors: list[str]) -> bool:
    if not path.is_file():
        errors.append(f"{label}: missing .dockerignore")
        return False
    entries = {
        line.strip()
        for line in path.read_text(encoding="utf-8").splitlines()
        if line.strip() and not line.strip().startswith("#")
    }
    missing = [req for req in REQUIRED_DOCKERIGNORE_ENTRIES if req not in entries]
    if missing:
        errors.append(f"{label}: .dockerignore missing required entries {', '.join(missing)}")
    return True


def _validate_dockerfile(path: pathlib.Path, service: str, errors: list[str]) -> bool:
    if not path.is_file():
        errors.append(f"{service}/Dockerfile: missing Dockerfile")
        return False

    from_refs: list[str] = []
    last_user: str | None = None
    has_sigterm = False
    has_healthcheck = False

    for raw in path.read_text(encoding="utf-8").splitlines():
        line = raw.strip()
        if not line or line.startswith("#"):
            continue
        m_from = FROM_RE.match(line)
        if m_from:
            from_refs.append(m_from.group(1))
            continue
        m_user = USER_RE.match(line)
        if m_user:
            last_user = m_user.group(1)
            continue
        if SIGTERM_RE.match(line):
            has_sigterm = True
            continue
        if HEALTHCHECK_RE.match(line):
            has_healthcheck = True
            continue
        m_cmd = RUNTIME_CMD_RE.match(line)
        if m_cmd and BUILD_TOOL_RE.search(m_cmd.group(1)):
            errors.append(f"{service}/Dockerfile: runtime ENTRYPOINT/CMD must not invoke build tools")
        if SECRET_RE.match(line):
            errors.append(f"{service}/Dockerfile: embedded secret detected in ENV/ARG")

    if len(from_refs) < 2:
        errors.append(f"{service}/Dockerfile: must be multi-stage (found {len(from_refs)} FROM stage)")
    for ref in from_refs:
        low = ref.lower()
        if ":latest" in low:
            errors.append(f"{service}/Dockerfile: forbidden :latest tag in '{ref}'")
        if not SHA256_RE.search(low):
            errors.append(f"{service}/Dockerfile: base image must be pinned with @sha256:<64-hex> digest ('{ref}')")
        if not JAVA25_RE.search(low):
            errors.append(f"{service}/Dockerfile: base image must pin Java 25 LTS ('{ref}')")

    if not last_user or last_user.lower() in {"root", "0"} or last_user.lower().startswith(("0:", "root:")):
        errors.append(f"{service}/Dockerfile: must declare a non-root USER (found {last_user!r})")
    if not has_sigterm:
        errors.append(f"{service}/Dockerfile: missing STOPSIGNAL SIGTERM")
    if not has_healthcheck:
        errors.append(f"{service}/Dockerfile: missing HEALTHCHECK instruction")
    return True


def _validate_compose_and_env(repo_root: pathlib.Path, errors: list[str]) -> None:
    compose_path = repo_root / COMPOSE_REL
    if not compose_path.is_file():
        errors.append(f"{COMPOSE_REL}: missing Java services compose overlay")
    else:
        text = compose_path.read_text(encoding="utf-8")
        if re.search(r"^\s*version\s*:", text, re.MULTILINE):
            errors.append(f"{COMPOSE_REL}: Compose Spec forbids top-level version: key")
        if ":latest" in text.lower():
            errors.append(f"{COMPOSE_REL}: forbidden :latest image tag")
        for svc_name in COMPOSE_SERVICE_NAMES:
            if not re.search(rf"^\s{{2}}{re.escape(svc_name)}\s*:", text, re.MULTILINE):
                errors.append(f"{COMPOSE_REL}: missing service definition '{svc_name}'")
        for token in ("mem_limit:", "cpus:", "healthcheck:", "127.0.0.1:", "read_only: true"):
            if token not in text:
                errors.append(f"{COMPOSE_REL}: missing required hardening setting '{token}'")

    env_path = repo_root / ENV_EXAMPLE_REL
    if not env_path.is_file():
        errors.append(f"{ENV_EXAMPLE_REL}: missing .env.example template")
    else:
        env_text = env_path.read_text(encoding="utf-8")
        for key in REQUIRED_ENV_PORT_KEYS:
            if not re.search(rf"^{re.escape(key)}=\S+", env_text, re.MULTILINE):
                errors.append(f"{ENV_EXAMPLE_REL}: missing template key '{key}'")


def validate_repo(repo_root: pathlib.Path) -> JavaDockerfileValidationResult:
    errors: list[str] = []
    services_checked = 0
    dockerignores_checked = 0

    if _validate_dockerignore(repo_root / ".dockerignore", ".dockerignore", errors):
        dockerignores_checked += 1

    for svc in JAVA_SERVICES:
        if _validate_dockerfile(repo_root / svc / "Dockerfile", svc, errors):
            services_checked += 1
        if _validate_dockerignore(repo_root / svc / ".dockerignore", f"{svc}/.dockerignore", errors):
            dockerignores_checked += 1

    _validate_compose_and_env(repo_root, errors)
    return JavaDockerfileValidationResult(
        valid=len(errors) == 0,
        services_checked=services_checked,
        dockerignores_checked=dockerignores_checked,
        errors=tuple(errors),
    )


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="Validate OPF-61 Java 25 LTS Dockerfiles and compose overlay.")
    parser.add_argument("--repo-root", type=pathlib.Path, default=pathlib.Path("."))
    args = parser.parse_args(argv)
    res = validate_repo(args.repo_root.resolve())
    if not res.valid:
        for err in res.errors:
            print(f"[java-dockerfiles] FAIL: {err}", file=sys.stderr)
        return 1
    print(
        f"[java-dockerfiles] PASS services={res.services_checked} "
        f"dockerignores={res.dockerignores_checked}"
    )
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
