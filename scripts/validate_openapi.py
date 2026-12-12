#!/usr/bin/env python3
"""Stdlib OpenAPI 3.1 contract validator for CI (paths, operations, security, $ref integrity)."""

from __future__ import annotations

import argparse
import dataclasses
import json
import pathlib
import sys
from typing import Any

HTTP_METHODS = frozenset({"get", "post", "put", "patch", "delete", "options", "head", "trace"})
REQUIRED_CORE_PATHS = ("/souq/tpps/apply", "/internal/sca/consent", "/internal/keycloak/provision")


@dataclasses.dataclass(frozen=True)
class OpenApiValidationResult:
    valid: bool
    path_count: int
    operation_count: int
    ref_count: int
    errors: tuple[str, ...]


def _strip_inline_comment(line: str) -> str:
    in_single = False
    in_double = False
    for idx, ch in enumerate(line):
        if ch == "'" and not in_double:
            in_single = not in_single
        elif ch == '"' and not in_single:
            in_double = not in_double
        elif ch == "#" and not in_single and not in_double and (idx == 0 or line[idx - 1].isspace()):
            return line[:idx].rstrip()
    return line.rstrip()


def _parse_scalar(raw: str) -> Any:
    val = raw.strip()
    if val == "[]":
        return []
    if val == "{}":
        return {}
    if val in {"true", "True"}:
        return True
    if val in {"false", "False"}:
        return False
    if val in {"null", "~", ""}:
        return None
    if (val.startswith("'") and val.endswith("'")) or (val.startswith('"') and val.endswith('"')):
        return val[1:-1]
    try:
        if val.isdigit() or (val.startswith("-") and val[1:].isdigit()):
            return int(val)
    except ValueError:
        pass
    return val


def _split_key_val(content: str) -> tuple[str, str | None] | None:
    in_single = False
    in_double = False
    for idx, ch in enumerate(content):
        if ch == "'" and not in_double:
            in_single = not in_single
        elif ch == '"' and not in_single:
            in_double = not in_double
        elif ch == ":" and not in_single and not in_double:
            if idx + 1 == len(content) or content[idx + 1].isspace():
                key = str(_parse_scalar(content[:idx]))
                rest = content[idx + 1 :].strip()
                return key, (rest if rest else None)
    return None


def _next_nonempty_line(lines: list[str], start: int) -> tuple[int, int, str] | None:
    idx = start
    while idx < len(lines):
        cleaned = _strip_inline_comment(lines[idx])
        if cleaned.strip():
            indent = len(cleaned) - len(cleaned.lstrip(" "))
            return idx, indent, cleaned.strip()
        idx += 1
    return None


def _parse_block(lines: list[str], start: int, min_indent: int) -> tuple[Any, int]:
    first = _next_nonempty_line(lines, start)
    if first is None or first[1] < min_indent:
        return {}, len(lines)
    _, base_indent, text = first
    if text.startswith("- ") or text == "-":
        items: list[Any] = []
        idx = first[0]
        while idx < len(lines):
            nxt = _next_nonempty_line(lines, idx)
            if nxt is None or nxt[1] < base_indent:
                break
            cur_idx, cur_indent, cur_text = nxt
            if cur_indent != base_indent or not (cur_text.startswith("- ") or cur_text == "-"):
                break
            after_dash = cur_text[1:].strip()
            idx = cur_idx + 1
            if not after_dash:
                val, idx = _parse_block(lines, idx, cur_indent + 1)
                items.append(val)
                continue
            kv = _split_key_val(after_dash)
            if kv is not None:
                item_dict: dict[str, Any] = {}
                key, rest = kv
                key_indent = cur_indent + 2
                if rest is None:
                    val, idx = _parse_block(lines, idx, key_indent + 1)
                else:
                    val = _parse_scalar(rest)
                item_dict[key] = val
                more, idx = _parse_mapping(lines, idx, key_indent, item_dict)
                items.append(more)
            else:
                items.append(_parse_scalar(after_dash))
        return items, idx
    return _parse_mapping(lines, first[0], base_indent, {})


def _parse_mapping(
    lines: list[str], start: int, base_indent: int, target: dict[str, Any]
) -> tuple[dict[str, Any], int]:
    idx = start
    while idx < len(lines):
        nxt = _next_nonempty_line(lines, idx)
        if nxt is None or nxt[1] < base_indent:
            break
        cur_idx, cur_indent, cur_text = nxt
        if cur_indent != base_indent or cur_text.startswith("- ") or cur_text == "-":
            break
        kv = _split_key_val(cur_text)
        if kv is None:
            idx = cur_idx + 1
            continue
        key, rest = kv
        idx = cur_idx + 1
        if rest in {">", "|", ">-", "|-"}:
            folded: list[str] = []
            while idx < len(lines):
                raw_line = lines[idx]
                if not raw_line.strip():
                    idx += 1
                    continue
                line_indent = len(raw_line) - len(raw_line.lstrip(" "))
                if line_indent <= base_indent:
                    break
                folded.append(raw_line.strip())
                idx += 1
            target[key] = " ".join(folded)
        elif rest is None:
            child_info = _next_nonempty_line(lines, idx)
            if child_info is not None and (
                child_info[1] > base_indent
                or (
                    child_info[1] == base_indent
                    and (child_info[2].startswith("- ") or child_info[2] == "-")
                )
            ):
                child_val, idx = _parse_block(lines, idx, child_info[1])
                target[key] = child_val
            else:
                target[key] = {}
        else:
            target[key] = _parse_scalar(rest)
    return target, idx


def load_spec(path: pathlib.Path) -> dict[str, Any]:
    raw = path.read_text(encoding="utf-8")
    stripped = raw.lstrip()
    if stripped.startswith("{"):
        parsed = json.loads(raw)
        if not isinstance(parsed, dict):
            raise ValueError("OpenAPI root must be an object")
        return parsed
    lines = raw.splitlines()
    parsed, _ = _parse_block(lines, 0, 0)
    if not isinstance(parsed, dict):
        raise ValueError("OpenAPI YAML root must be a mapping")
    return parsed


def _resolve_json_pointer(root: Any, ref: str) -> bool:
    if not ref.startswith("#/"):
        return False
    parts = [p.replace("~1", "/").replace("~0", "~") for p in ref[2:].split("/")]
    cur = root
    for part in parts:
        if isinstance(cur, dict) and part in cur:
            cur = cur[part]
        elif isinstance(cur, list) and part.isdigit() and int(part) < len(cur):
            cur = cur[int(part)]
        else:
            return False
    return True


def _collect_refs(node: Any, out: list[str]) -> None:
    if isinstance(node, dict):
        if "$ref" in node and isinstance(node["$ref"], str):
            out.append(node["$ref"])
        for val in node.values():
            _collect_refs(val, out)
    elif isinstance(node, list):
        for item in node:
            _collect_refs(item, out)


def validate_file(path: pathlib.Path) -> OpenApiValidationResult:
    errors: list[str] = []
    if not path.is_file():
        return OpenApiValidationResult(False, 0, 0, 0, (f"missing spec file: {path}",))

    spec = load_spec(path)
    version = str(spec.get("openapi", ""))
    if not version.startswith("3.1."):
        errors.append(f"openapi version must be 3.1.x, got {version!r}")

    info = spec.get("info")
    if not isinstance(info, dict):
        errors.append("missing info mapping")
    else:
        if not str(info.get("title", "")).strip():
            errors.append("missing info.title")
        if not str(info.get("version", "")).strip():
            errors.append("missing info.version")

    paths = spec.get("paths")
    op_count = 0
    if not isinstance(paths, dict) or not paths:
        errors.append("paths must be a non-empty mapping")
    else:
        for required_path in REQUIRED_CORE_PATHS:
            if required_path not in paths:
                errors.append(f"missing required contract path: {required_path}")

        for api_path, path_item in paths.items():
            if not str(api_path).startswith("/"):
                errors.append(f"path must start with '/': {api_path}")
            if not isinstance(path_item, dict):
                errors.append(f"path item must be a mapping: {api_path}")
                continue
            for method, operation in path_item.items():
                if str(method).lower() not in HTTP_METHODS:
                    continue
                op_count += 1
                if not isinstance(operation, dict):
                    errors.append(f"{method} {api_path}: operation must be a mapping")
                    continue
                if not str(operation.get("operationId", "")).strip():
                    errors.append(f"{method} {api_path}: missing operationId")
                responses = operation.get("responses")
                if not isinstance(responses, dict) or not responses:
                    errors.append(f"{method} {api_path}: missing non-empty responses")
                if (str(api_path).startswith("/internal/") or str(api_path).startswith("/souq/")) and not operation.get("security"):
                    errors.append(f"{method} {api_path}: protected endpoint missing security requirement")

    refs: list[str] = []
    _collect_refs(spec, refs)
    for ref in refs:
        if not _resolve_json_pointer(spec, ref):
            errors.append(f"unresolved $ref target: {ref}")

    return OpenApiValidationResult(
        valid=len(errors) == 0,
        path_count=len(paths) if isinstance(paths, dict) else 0,
        operation_count=op_count,
        ref_count=len(refs),
        errors=tuple(errors),
    )


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="Validate OPF OpenAPI 3.1 contract.")
    parser.add_argument(
        "--spec",
        default="docs/api/opf-agentive-platform-v4-api-contract-v0.1.0-openapi-3.1.yaml",
        help="Path to OpenAPI 3.1 YAML/JSON file",
    )
    args = parser.parse_args(argv)
    result = validate_file(pathlib.Path(args.spec))
    if result.valid:
        print(
            f"[openapi] PASS {args.spec}: paths={result.path_count} "
            f"operations={result.operation_count} refs={result.ref_count}"
        )
        return 0
    print(f"[openapi] FAIL {args.spec}:")
    for err in result.errors:
        print(f"  - {err}")
    return 1


if __name__ == "__main__":
    raise SystemExit(main())
