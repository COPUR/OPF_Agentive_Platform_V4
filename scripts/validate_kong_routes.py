#!/usr/bin/env python3
"""Stdlib validator for Kong declarative routes, TPP quotas, mTLS, and replay/correlation controls."""

from __future__ import annotations

import argparse
import dataclasses
import pathlib
from typing import Any


@dataclasses.dataclass(frozen=True)
class KongValidationResult:
    valid: bool
    service_count: int
    route_count: int
    errors: tuple[str, ...]


def _parse_scalar(raw: str) -> Any:
    val = raw.strip()
    if val in {"true", "True"}:
        return True
    if val in {"false", "False"}:
        return False
    if (val.startswith('"') and val.endswith('"')) or (val.startswith("'") and val.endswith("'")):
        return val[1:-1]
    if val.isdigit():
        return int(val)
    return val


def _next_line(lines: list[str], start: int) -> tuple[int, int, str] | None:
    idx = start
    while idx < len(lines):
        raw = lines[idx]
        trimmed = raw.split("#", 1)[0].rstrip() if raw.lstrip().startswith("#") else raw.rstrip()
        if trimmed.strip():
            indent = len(trimmed) - len(trimmed.lstrip(" "))
            return idx, indent, trimmed.strip()
        idx += 1
    return None


def _split_kv(text: str) -> tuple[str, str | None] | None:
    if ":" not in text:
        return None
    idx = text.index(":")
    if idx + 1 < len(text) and not text[idx + 1].isspace():
        return None
    key = text[:idx].strip().strip("'\"")
    rest = text[idx + 1 :].strip()
    return key, (rest if rest else None)


def _parse_block(lines: list[str], start: int, min_indent: int) -> tuple[Any, int]:
    first = _next_line(lines, start)
    if first is None or first[1] < min_indent:
        return {}, len(lines)
    _, base_indent, text = first
    if text.startswith("- "):
        items: list[Any] = []
        idx = first[0]
        while idx < len(lines):
            nxt = _next_line(lines, idx)
            if nxt is None or nxt[1] < base_indent:
                break
            cur_idx, cur_indent, cur_text = nxt
            if cur_indent != base_indent or not cur_text.startswith("- "):
                break
            after = cur_text[2:].strip()
            idx = cur_idx + 1
            kv = _split_kv(after)
            if kv is not None:
                entry: dict[str, Any] = {}
                k, rest = kv
                entry[k] = _parse_block(lines, idx, cur_indent + 3)[0] if rest is None else _parse_scalar(rest)
                if rest is None:
                    _, idx = _parse_block(lines, idx, cur_indent + 3)
                more, idx = _parse_map(lines, idx, cur_indent + 2, entry)
                items.append(more)
            else:
                items.append(_parse_scalar(after))
        return items, idx
    return _parse_map(lines, first[0], base_indent, {})


def _parse_map(
    lines: list[str], start: int, base_indent: int, out: dict[str, Any]
) -> tuple[dict[str, Any], int]:
    idx = start
    while idx < len(lines):
        nxt = _next_line(lines, idx)
        if nxt is None or nxt[1] < base_indent:
            break
        cur_idx, cur_indent, cur_text = nxt
        if cur_indent != base_indent or cur_text.startswith("- "):
            break
        kv = _split_kv(cur_text)
        if kv is None:
            idx = cur_idx + 1
            continue
        key, rest = kv
        idx = cur_idx + 1
        if rest is None:
            child_info = _next_line(lines, idx)
            if child_info is not None and child_info[1] > base_indent:
                val, idx = _parse_block(lines, idx, child_info[1])
                out[key] = val
            else:
                out[key] = {}
        else:
            out[key] = _parse_scalar(rest)
    return out, idx


def _plugin_map(plugins: Any) -> dict[str, dict[str, Any]]:
    result: dict[str, dict[str, Any]] = {}
    if not isinstance(plugins, list):
        return result
    for plugin in plugins:
        if isinstance(plugin, dict) and plugin.get("name"):
            result[str(plugin["name"])] = plugin.get("config") or {}
    return result


def validate_file(path: pathlib.Path) -> KongValidationResult:
    if not path.is_file():
        return KongValidationResult(False, 0, 0, (f"missing kong config: {path}",))
    doc, _ = _parse_block(path.read_text(encoding="utf-8").splitlines(), 0, 0)
    errors: list[str] = []
    if str(doc.get("_format_version", "")) != "3.0":
        errors.append(f"_format_version must be '3.0', got {doc.get('_format_version')!r}")

    services = doc.get("services")
    if not isinstance(services, list) or not services:
        return KongValidationResult(False, 0, 0, tuple(errors + ["missing services list"]))

    route_count = 0
    for svc in services:
        svc_name = str(svc.get("name", "<unnamed>"))
        svc_plugins = _plugin_map(svc.get("plugins"))
        if "mtls-auth" not in svc_plugins:
            errors.append(f"service {svc_name}: missing mtls-auth plugin")

        routes = svc.get("routes")
        if not isinstance(routes, list) or not routes:
            errors.append(f"service {svc_name}: missing routes")
            continue

        for route in routes:
            route_count += 1
            rname = str(route.get("name", f"{svc_name}-route"))
            protocols = route.get("protocols") or []
            if protocols != ["https"] or route.get("https_redirect_status_code") != 426:
                errors.append(f"route {rname}: must enforce https-only with 426 redirect")

            tags = [str(t) for t in (route.get("tags") or [])]
            for prefix in ("owner:", "audience:", "replay-protection:"):
                if not any(tag.startswith(prefix) for tag in tags):
                    errors.append(f"route {rname}: missing {prefix} governance tag")

            plugins = _plugin_map(route.get("plugins"))
            acl_cfg = plugins.get("acl")
            if not acl_cfg or not acl_cfg.get("allow") or "*" in acl_cfg.get("allow", []):
                errors.append(f"route {rname}: invalid or wildcard ACL allowlist")

            rl_cfg = plugins.get("rate-limiting")
            if (
                not rl_cfg
                or not isinstance(rl_cfg.get("minute"), int)
                or rl_cfg.get("limit_by") not in {"credential", "consumer"}
                or rl_cfg.get("fault_tolerant") is not False
            ):
                errors.append(f"route {rname}: missing strict credential-scoped rate-limiting quota")

            corr_cfg = plugins.get("correlation-id")
            if not corr_cfg or corr_cfg.get("header_name") != "X-FAPI-Interaction-ID":
                errors.append(f"route {rname}: missing X-FAPI-Interaction-ID correlation-id plugin")

            if "request-size-limiting" not in plugins:
                errors.append(f"route {rname}: missing request-size-limiting spike/payload guard")

    return KongValidationResult(
        valid=len(errors) == 0,
        service_count=len(services),
        route_count=route_count,
        errors=tuple(errors),
    )


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="Validate Kong gateway routes and TPP quotas.")
    parser.add_argument("--config", default="infrastructure/sandbox/kong/kong.yml")
    args = parser.parse_args(argv)
    res = validate_file(pathlib.Path(args.config))
    if res.valid:
        print(f"[kong] PASS {args.config}: services={res.service_count} routes={res.route_count}")
        return 0
    print(f"[kong] FAIL {args.config}:")
    for err in res.errors:
        print(f"  - {err}")
    return 1


if __name__ == "__main__":
    raise SystemExit(main())
