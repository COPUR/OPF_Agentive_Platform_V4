#!/usr/bin/env python3
"""Generate and verify a deterministic, secret-free CAB/ARB evidence pack from repo governance artifacts."""

from __future__ import annotations

import argparse
import dataclasses
import hashlib
import json
import pathlib
import re

REQUIRED_GOVERNANCE_FILES = (
    "TODO.md",
    "BACKLOG.md",
    "docs/w3c_traceability_v4.md",
    "docs/api/opf-agentive-platform-v4-api-contract-v0.1.0-openapi-3.1.yaml",
)
SECRET_LEAK_RE = re.compile(
    r"(AKIA[0-9A-Z]{16}|AIza[0-9A-Za-z_-]{35}|-----BEGIN [A-Z ]+PRIVATE KEY-----|ghp_[0-9A-Za-z]{20,})"
)


@dataclasses.dataclass(frozen=True)
class CabArbPackResult:
    valid: bool
    adrs: tuple[str, ...]
    json_path: pathlib.Path
    markdown_path: pathlib.Path
    errors: tuple[str, ...]


def _sha256_file(path: pathlib.Path) -> str:
    digest = hashlib.sha256()
    with path.open("rb") as handle:
        for chunk in iter(lambda: handle.read(65536), b""):
            digest.update(chunk)
    return digest.hexdigest()


def _record_clean_artifact(
    path: pathlib.Path,
    rel: str,
    errors: list[str],
    artifacts: list[dict[str, str]],
) -> None:
    raw = path.read_text(encoding="utf-8", errors="replace")
    if SECRET_LEAK_RE.search(raw):
        errors.append(f"potential secret pattern detected in {rel}")
    artifacts.append({"path": rel, "sha256": _sha256_file(path)})


def build_evidence_pack(
    repo_root: pathlib.Path,
    out_dir: pathlib.Path,
    *,
    write_outputs: bool = True,
) -> CabArbPackResult:
    errors: list[str] = []
    artifacts: list[dict[str, str]] = []

    for rel in REQUIRED_GOVERNANCE_FILES:
        target = repo_root / rel
        if not target.is_file():
            errors.append(f"missing required governance artifact: {rel}")
            continue
        _record_clean_artifact(target, rel, errors, artifacts)

    adr_dir = repo_root / "docs/architecture_decisions"
    adr_paths = (
        sorted(p for p in adr_dir.glob("*.md") if p.name.lower() != "readme.md")
        if adr_dir.is_dir()
        else []
    )
    if not adr_paths:
        errors.append("missing required governance artifact: docs/architecture_decisions/*.md")

    adr_names = tuple(p.relative_to(repo_root).as_posix() for p in adr_paths)
    for adr_path in adr_paths:
        _record_clean_artifact(adr_path, adr_path.relative_to(repo_root).as_posix(), errors, artifacts)

    json_path = out_dir / "cab-arb-evidence-pack.json"
    markdown_path = out_dir / "cab-arb-evidence-pack.md"
    valid = len(errors) == 0

    if write_outputs and valid:
        out_dir.mkdir(parents=True, exist_ok=True)
        payload = {
            "status": "READY_FOR_CAB_ARB",
            "adrCount": len(adr_names),
            "adrs": list(adr_names),
            "artifacts": artifacts,
        }
        json_path.write_text(json.dumps(payload, indent=2) + "\n", encoding="utf-8")

        lines = [
            "# CAB / ARB Automated Evidence Pack",
            "",
            "- **Status:** `READY_FOR_CAB_ARB`",
            f"- **ADR Count:** `{len(adr_names)}`",
            f"- **Verified Artifacts:** `{len(artifacts)}`",
            "",
            "## Artifact Digests (SHA-256)",
            "| Path | SHA-256 |",
            "|---|---|",
        ]
        for item in artifacts:
            lines.append(f"| `{item['path']}` | `{item['sha256']}` |")
        markdown_path.write_text("\n".join(lines) + "\n", encoding="utf-8")

    return CabArbPackResult(
        valid=valid,
        adrs=adr_names,
        json_path=json_path,
        markdown_path=markdown_path,
        errors=tuple(errors),
    )


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="Generate and verify CAB/ARB evidence pack.")
    parser.add_argument("--repo-root", type=pathlib.Path, default=pathlib.Path("."))
    parser.add_argument("--out-dir", type=pathlib.Path, default=pathlib.Path("/tmp/opf-cab-arb-pack"))
    parser.add_argument("--verify-only", action="store_true")
    args = parser.parse_args(argv)

    result = build_evidence_pack(args.repo_root, args.out_dir, write_outputs=not args.verify_only)
    if not result.valid:
        for err in result.errors:
            print(f"[cab-arb] FAIL: {err}")
        return 1
    print(f"[cab-arb] PASS status=READY_FOR_CAB_ARB adrs={len(result.adrs)}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
