#!/usr/bin/env python3
"""Validate Spring Boot >= 4.1.3 and latest Java LTS (currently 25, --release 25, major 69)."""

from __future__ import annotations

import argparse
import dataclasses
import pathlib
import re

SPRING_BOOT_MODULES = (
    "ai-patterns",
    "cognitive-layer",
    "mediator-layer",
    "anti-corruption-layer",
    "identity-access/party-data-service",
)
ALL_JAVA_MODULES = SPRING_BOOT_MODULES + ("opf-nebras-java-sdk",)
MIN_SPRING_BOOT_VERSION = (4, 1, 3)
LATEST_JAVA_LTS = "25"
LATEST_JAVA_LTS_CLASS_MAJOR = 69


def _parse_version_tuple(raw_version: str) -> tuple[int, ...]:
    parts = re.match(r"^\s*(\d+)\.(\d+)(?:\.(\d+))?", raw_version)
    if not parts:
        return ()
    return tuple(int(p) for p in parts.groups(default="0"))


@dataclasses.dataclass(frozen=True)
class JavaLtsBoot4Result:
    valid: bool
    spring_boot_modules_verified: int
    java_lts_modules_verified: int
    checked_classfiles: int
    errors: tuple[str, ...]


def read_classfile_major(class_path: pathlib.Path) -> int:
    header = class_path.read_bytes()[:8]
    if len(header) < 8 or header[:4] != b"\xca\xfe\xba\xbe":
        raise ValueError(f"invalid classfile magic header: {class_path}")
    return int.from_bytes(header[6:8], "big")


def _validate_workflow_java_lts(repo_root: pathlib.Path) -> list[str]:
    wf_path = repo_root / ".github" / "workflows" / "opf-devsecops-v4.yml"
    if not wf_path.is_file():
        return [".github/workflows/opf-devsecops-v4.yml: missing workflow file"]
    wf_text = wf_path.read_text(encoding="utf-8")
    m = re.search(
        r"distribution:\s*([A-Za-z0-9_-]+)\s*\n\s*java-version:\s*[\"']?([^\"'\s]+)[\"']?",
        wf_text,
    )
    if not m:
        return [".github/workflows/opf-devsecops-v4.yml: missing setup-java distribution/java-version"]
    errs: list[str] = []
    if m.group(1) != "temurin":
        errs.append(f".github/workflows/opf-devsecops-v4.yml: expected distribution temurin, found {m.group(1)}")
    if m.group(2) != LATEST_JAVA_LTS:
        errs.append(
            f".github/workflows/opf-devsecops-v4.yml: expected latest Java LTS {LATEST_JAVA_LTS}, found {m.group(2)}"
        )
    return errs


FORBIDDEN_SOURCE_IDIOMS: tuple[tuple[str, re.Pattern[str], str], ...] = (
    (
        "com.fasterxml.jackson.databind",
        re.compile(r"\bcom\.fasterxml\.jackson\.databind\b"),
        "migrate to tools.jackson.databind",
    ),
    (
        "org.springframework.retry",
        re.compile(r"\borg\.springframework\.retry\b"),
        "Spring Kafka 4 removed spring-retry; use org.springframework.kafka.annotation.BackOff",
    ),
    ("javax.servlet", re.compile(r"\bjavax\.servlet\b"), "migrate to jakarta.servlet"),
    ("javax.persistence", re.compile(r"\bjavax\.persistence\b"), "migrate to jakarta.persistence"),
    ("javax.validation", re.compile(r"\bjavax\.validation\b"), "migrate to jakarta.validation"),
    ("@MockBean", re.compile(r"@MockBean\b"), "Boot 4 removed @MockBean; use @MockitoBean"),
    ("@SpyBean", re.compile(r"@SpyBean\b"), "Boot 4 removed @SpyBean; use @MockitoSpyBean"),
    (
        "WebSecurityConfigurerAdapter",
        re.compile(r"\bWebSecurityConfigurerAdapter\b"),
        "Spring Security 7 uses SecurityFilterChain beans",
    ),
)

FORBIDDEN_CLASSIC_STARTERS: tuple[tuple[str, str], ...] = (
    ("spring-boot-starter-web", "migrate to spring-boot-starter-webmvc"),
    (
        "spring-boot-starter-oauth2-resource-server",
        "migrate to spring-boot-starter-security-oauth2-resource-server",
    ),
    ("spring-boot-starter-oauth2-client", "migrate to spring-boot-starter-security-oauth2-client"),
    (
        "spring-boot-starter-oauth2-authorization-server",
        "migrate to spring-boot-starter-security-oauth2-authorization-server",
    ),
    ("spring-boot-starter-aop", "migrate to spring-boot-starter-aspectj"),
)


def _validate_boot4_starters(module: str, pom_text: str) -> list[str]:
    errs: list[str] = []
    for artifact_id, hint in FORBIDDEN_CLASSIC_STARTERS:
        if re.search(rf"<artifactId>\s*{re.escape(artifact_id)}\s*</artifactId>", pom_text):
            errs.append(f"{module}/pom.xml: deprecated classic starter {artifact_id} ({hint})")
    return errs


def _validate_boot4_sources(repo_root: pathlib.Path, module: str) -> list[str]:
    src_dir = repo_root / module / "src"
    if not src_dir.is_dir():
        return []
    errs: list[str] = []
    for java_path in sorted(src_dir.rglob("*.java")):
        content = java_path.read_text(encoding="utf-8")
        rel = java_path.relative_to(repo_root)
        for token, pattern, hint in FORBIDDEN_SOURCE_IDIOMS:
            if pattern.search(content):
                errs.append(f"{rel}: forbidden legacy {token} idiom ({hint})")
    return errs


def validate_repo(repo_root: pathlib.Path, check_classfiles: bool = False) -> JavaLtsBoot4Result:
    errors: list[str] = _validate_workflow_java_lts(repo_root)
    boot_ok = 0
    java_lts_ok = 0
    checked_classes = 0

    for module in ALL_JAVA_MODULES:
        pom_path = repo_root / module / "pom.xml"
        if not pom_path.is_file():
            errors.append(f"{module}: missing pom.xml")
            continue
        pom_text = pom_path.read_text(encoding="utf-8")
        errors.extend(_validate_boot4_starters(module, pom_text))
        errors.extend(_validate_boot4_sources(repo_root, module))

        if module in SPRING_BOOT_MODULES:
            boot_m = (
                re.search(r"<artifactId>spring-boot-starter-parent</artifactId>\s*<version>([^<]+)</version>", pom_text)
                or re.search(r"<spring-boot\.version>([^<]+)</spring-boot\.version>", pom_text)
            )
            if not boot_m:
                errors.append(f"{module}: missing Spring Boot version")
            else:
                ver_str = boot_m.group(1).strip()
                ver_tuple = _parse_version_tuple(ver_str)
                if not ver_tuple or ver_tuple[0] != 4 or ver_tuple < MIN_SPRING_BOOT_VERSION:
                    min_str = ".".join(str(x) for x in MIN_SPRING_BOOT_VERSION)
                    errors.append(f"{module}: expected Spring Boot >= {min_str} (4.x), found {ver_str}")
                else:
                    boot_ok += 1

        release_m = re.search(
            r"<(?:java\.version|maven\.compiler\.release)>([^<]+)</(?:java\.version|maven\.compiler\.release)>",
            pom_text,
        )
        if not release_m:
            errors.append(f"{module}: missing Java {LATEST_JAVA_LTS} release property (<java.version> or <maven.compiler.release>)")
        elif release_m.group(1).strip() != LATEST_JAVA_LTS:
            errors.append(f"{module}: expected Java {LATEST_JAVA_LTS} bytecode release, found {release_m.group(1).strip()}")
        else:
            extra_bad = [
                tag
                for tag in ("maven.compiler.source", "maven.compiler.target")
                for m_extra in [re.search(rf"<{re.escape(tag)}>([^<]+)</{re.escape(tag)}>", pom_text)]
                if m_extra and m_extra.group(1).strip() != LATEST_JAVA_LTS
            ]
            if extra_bad:
                errors.append(f"{module}: {', '.join(extra_bad)} must match latest Java LTS {LATEST_JAVA_LTS}")
            else:
                java_lts_ok += 1

        if check_classfiles:
            classes_dir = repo_root / module / "target" / "classes"
            if not classes_dir.is_dir():
                errors.append(f"{module}: missing compiled target/classes directory")
            else:
                class_paths = sorted(classes_dir.rglob("*.class"))
                if not class_paths:
                    errors.append(f"{module}: no compiled .class files under target/classes")
                for cp in class_paths:
                    checked_classes += 1
                    major = read_classfile_major(cp)
                    if major != LATEST_JAVA_LTS_CLASS_MAJOR:
                        errors.append(
                            f"{module}: expected classfile major {LATEST_JAVA_LTS_CLASS_MAJOR} "
                            f"(--release {LATEST_JAVA_LTS}), found {major} in {cp.name}"
                        )
                        break

    return JavaLtsBoot4Result(
        valid=len(errors) == 0,
        spring_boot_modules_verified=boot_ok,
        java_lts_modules_verified=java_lts_ok,
        checked_classfiles=checked_classes,
        errors=tuple(errors),
    )


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="Validate Spring Boot 4.1.x and latest Java LTS bytecode alignment.")
    parser.add_argument("--repo-root", type=pathlib.Path, default=pathlib.Path("."))
    parser.add_argument("--check-classfiles", action="store_true")
    args = parser.parse_args(argv)
    res = validate_repo(args.repo_root, check_classfiles=args.check_classfiles)
    if not res.valid:
        for err in res.errors:
            print(f"[java-lts-boot4] FAIL: {err}")
        return 1
    print(
        f"[java-lts-boot4] PASS boot4={res.spring_boot_modules_verified} "
        f"java_lts={LATEST_JAVA_LTS} modules={res.java_lts_modules_verified} classfiles={res.checked_classfiles}"
    )
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
