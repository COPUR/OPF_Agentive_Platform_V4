#!/usr/bin/env python3
"""Validate JVM, 12-factor, and container capacity controls across OPF Java microservices."""

from __future__ import annotations

import argparse
import dataclasses
import pathlib
import re

SERVICE_REQUIRED_KEYS: dict[str, tuple[str, ...]] = {
    "ai-patterns": (
        "spring.application.name",
        "spring.threads.virtual.enabled",
        "spring.lifecycle.timeout-per-shutdown-phase",
        "spring.kafka.listener.concurrency",
        "spring.mongodb.uri",
        "server.port",
        "server.shutdown",
        "server.tomcat.threads.max",
        "server.tomcat.threads.min-spare",
        "server.tomcat.accept-count",
        "server.tomcat.max-connections",
        "server.tomcat.connection-timeout",
        "management.endpoint.health.probes.enabled",
        "management.health.livenessstate.enabled",
        "management.health.readinessstate.enabled",
        "logging.pattern.console",
        "opf.fte.capacity.websocket-max-concurrent-tasks",
        "opf.fte.capacity.temporal-max-concurrent-activities",
    ),
    "cognitive-layer": (
        "spring.application.name",
        "spring.threads.virtual.enabled",
        "spring.lifecycle.timeout-per-shutdown-phase",
        "server.port",
        "server.shutdown",
        "server.tomcat.threads.max",
        "server.tomcat.threads.min-spare",
        "server.tomcat.accept-count",
        "server.tomcat.max-connections",
        "server.tomcat.connection-timeout",
        "management.endpoint.health.probes.enabled",
        "management.health.livenessstate.enabled",
        "management.health.readinessstate.enabled",
        "logging.pattern.console",
        "opf.temporal.target",
        "opf.cognitive.capacity.max-workflow-threads",
    ),
    "mediator-layer": (
        "spring.application.name",
        "spring.threads.virtual.enabled",
        "spring.lifecycle.timeout-per-shutdown-phase",
        "spring.kafka.listener.concurrency",
        "spring.datasource.hikari.maximum-pool-size",
        "spring.datasource.hikari.connection-timeout",
        "server.port",
        "server.shutdown",
        "server.tomcat.threads.max",
        "server.tomcat.threads.min-spare",
        "server.tomcat.accept-count",
        "server.tomcat.max-connections",
        "server.tomcat.connection-timeout",
        "management.endpoint.health.probes.enabled",
        "management.health.livenessstate.enabled",
        "management.health.readinessstate.enabled",
        "logging.pattern.console",
        "opf.mediator.capacity.outbox-workers",
    ),
    "anti-corruption-layer": (
        "spring.application.name",
        "spring.threads.virtual.enabled",
        "spring.lifecycle.timeout-per-shutdown-phase",
        "server.port",
        "server.shutdown",
        "server.tomcat.threads.max",
        "server.tomcat.threads.min-spare",
        "server.tomcat.accept-count",
        "server.tomcat.max-connections",
        "server.tomcat.connection-timeout",
        "management.endpoint.health.probes.enabled",
        "management.health.livenessstate.enabled",
        "management.health.readinessstate.enabled",
        "logging.pattern.console",
        "opf.acl.resilience.provider-timeout",
        "opf.acl.capacity.bulkhead-max-concurrent-calls",
    ),
    "identity-access/party-data-service": (
        "spring.application.name",
        "spring.threads.virtual.enabled",
        "spring.lifecycle.timeout-per-shutdown-phase",
        "spring.mongodb.uri",
        "server.port",
        "server.shutdown",
        "server.tomcat.threads.max",
        "server.tomcat.threads.min-spare",
        "server.tomcat.accept-count",
        "server.tomcat.max-connections",
        "server.tomcat.connection-timeout",
        "management.endpoint.health.probes.enabled",
        "management.health.livenessstate.enabled",
        "management.health.readinessstate.enabled",
        "logging.pattern.console",
        "opf.party.capacity.mongo-max-pool-size",
    ),
}

ALL_JAVA_MODULES: tuple[str, ...] = (
    *SERVICE_REQUIRED_KEYS.keys(),
    "opf-nebras-java-sdk",
)

CONSOLE_OUTPUT_RE = re.compile(r"System\.(out|err)\.print|\.printStackTrace\s*\(")
YAML_FORBIDDEN_FILE_LOG_RE = re.compile(r"^\s*file:\s*$|^\s*logging\.file\.(name|path):", re.MULTILINE)
UNBOUNDED_URI_KEYS = ("uri", "url", "target")
DEPRECATED_BOOT4_KEYS: dict[str, str] = {
    "spring.data.mongodb.uri": "spring.mongodb.uri",
}


@dataclasses.dataclass(frozen=True)
class CapacityValidationResult:
    valid: bool
    services_checked: int
    java_files_checked: int
    errors: tuple[str, ...]


def flatten_simple_yaml(text: str) -> dict[str, str]:
    """Flatten basic nested YAML mappings into dotted key -> scalar value pairs."""
    flat: dict[str, str] = {}
    stack: list[tuple[int, str]] = []
    for raw_line in text.splitlines():
        if not raw_line.strip() or raw_line.lstrip().startswith("#"):
            continue
        indent = len(raw_line) - len(raw_line.lstrip(" "))
        line = raw_line.strip()
        if line.startswith("- ") or ":" not in line:
            continue
        key, _, rest = line.partition(":")
        key = key.strip()
        val = rest.strip()
        while stack and stack[-1][0] >= indent:
            stack.pop()
        stack.append((indent, key))
        dotted = ".".join(part for _, part in stack)
        if val:
            flat[dotted] = val.strip("\"'")
    return flat


def validate_repo(repo_root: pathlib.Path) -> CapacityValidationResult:
    errors: list[str] = []
    java_files_checked = 0

    for service, required_keys in SERVICE_REQUIRED_KEYS.items():
        yml_path = repo_root / service / "src/main/resources/application.yml"
        if not yml_path.exists():
            errors.append(f"{service}: missing src/main/resources/application.yml")
            continue

        raw_yaml = yml_path.read_text(encoding="utf-8")
        flat = flatten_simple_yaml(raw_yaml)
        for req_key in required_keys:
            if req_key not in flat or not flat[req_key]:
                errors.append(f"{service}/src/main/resources/application.yml: missing required key {req_key}")

        if flat.get("server.shutdown") != "graceful":
            errors.append(f"{service}/src/main/resources/application.yml: server.shutdown must be 'graceful'")
        if flat.get("server.port", "") and "${" not in flat["server.port"]:
            errors.append(f"{service}/src/main/resources/application.yml: server.port must use env placeholder")
        if YAML_FORBIDDEN_FILE_LOG_RE.search(raw_yaml) or "logging.file.name" in flat or "logging.file.path" in flat:
            errors.append(f"{service}/src/main/resources/application.yml: forbidden local log file config (12-factor stdout only)")

        pom_path = repo_root / service / "pom.xml"
        has_probe_controller = any((repo_root / service / "src/main/java").rglob("KubernetesHealthProbesController.java"))
        if pom_path.exists() and not has_probe_controller and "spring-boot-starter-actuator" not in pom_path.read_text(encoding="utf-8"):
            errors.append(f"{service}: missing KubernetesHealthProbesController or spring-boot-starter-actuator for health probe endpoints")

        for deprecated_key, replacement in DEPRECATED_BOOT4_KEYS.items():
            if deprecated_key in flat:
                errors.append(
                    f"{service}/src/main/resources/application.yml: deprecated Boot 4 key {deprecated_key} (use {replacement})"
                )

        for key, value in flat.items():
            leaf = key.rsplit(".", 1)[-1]
            if leaf in UNBOUNDED_URI_KEYS and "${" not in value:
                errors.append(f"{service}/src/main/resources/application.yml: {key} must externalize endpoint via env placeholder")

    for mod in ALL_JAVA_MODULES:
        src_root = repo_root / mod / "src/main/java"
        if not src_root.exists():
            continue
        for java_file in sorted(src_root.rglob("*.java")):
            java_files_checked += 1
            text = java_file.read_text(encoding="utf-8")
            for idx, line in enumerate(text.splitlines(), start=1):
                if CONSOLE_OUTPUT_RE.search(line):
                    rel = java_file.relative_to(repo_root).as_posix()
                    errors.append(f"{rel}:{idx}: raw console output/stacktrace forbidden; use structured logger")

    return CapacityValidationResult(
        valid=len(errors) == 0,
        services_checked=len(SERVICE_REQUIRED_KEYS),
        java_files_checked=java_files_checked,
        errors=tuple(errors),
    )


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="Validate service capacity, 12-factor config, and structured logging.")
    parser.add_argument("--repo-root", type=pathlib.Path, default=pathlib.Path("."))
    args = parser.parse_args(argv)
    res = validate_repo(args.repo_root)
    if not res.valid:
        for err in res.errors:
            print(f"[capacity-12factor] FAIL: {err}")
        return 1
    print(f"[capacity-12factor] PASS services={res.services_checked} java_files={res.java_files_checked}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
