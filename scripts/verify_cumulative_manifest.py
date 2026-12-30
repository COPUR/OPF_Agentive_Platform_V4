#!/usr/bin/env python3
"""Verify cumulative MVP-3 regression manifest, source test integrity, Surefire execution, and JaCoCo line gate."""

from __future__ import annotations

import argparse
import pathlib
import re
import sys
import xml.etree.ElementTree as ET


def parse_manifest(path: pathlib.Path) -> tuple[list[tuple[str, str, str, str]], list[tuple[str, str, str, str]]]:
    section: str | None = None
    junit_entries: list[tuple[str, str, str, str]] = []
    node_entries: list[tuple[str, str, str, str]] = []
    for raw in path.read_text(encoding="utf-8").splitlines():
        line = raw.strip()
        if not line or line.startswith("#"):
            continue
        if line.startswith("[") and line.endswith("]"):
            section = line[1:-1]
            continue
        if section == "junit_unit_integration_contract_tests":
            parts = [p.strip() for p in line.split("|")]
            if len(parts) < 4:
                raise ValueError(f"Malformed JUnit manifest entry: {line}")
            junit_entries.append((parts[0], parts[1], parts[2], parts[3]))
        elif section == "frontend_and_node_suites":
            parts = [p.strip() for p in line.split("|")]
            if len(parts) < 4:
                raise ValueError(f"Malformed Node manifest entry: {line}")
            node_entries.append((parts[0], parts[1], parts[2], parts[3]))
    return junit_entries, node_entries


def verify_sources(
    junit_entries: list[tuple[str, str, str, str]],
    node_entries: list[tuple[str, str, str, str]],
    repo_root: pathlib.Path,
) -> list[str]:
    errors: list[str] = []
    checked_java: dict[pathlib.Path, str] = {}
    for mod, test_id, _tags, expected in junit_entries:
        if expected != "PASS":
            errors.append(f"Manifest entry is not PASS: {test_id} -> {expected}")
            continue
        cls_name, method_part = test_id.split("#", 1)
        method_name = method_part.split("(", 1)[0]
        src_path = repo_root / mod / "src" / "test" / "java" / pathlib.Path(*cls_name.split(".")).with_suffix(".java")
        if not src_path.is_file():
            errors.append(f"Inherited JUnit test file missing: {src_path}")
            continue
        content = checked_java.get(src_path)
        if content is None:
            content = src_path.read_text(encoding="utf-8")
            checked_java[src_path] = content
            if re.search(r"^\s*@(?:Disabled|Ignore)\b", content, flags=re.MULTILINE):
                errors.append(f"Disabled/Ignored test detected in {src_path}")
        if not re.search(rf"\b{re.escape(method_name)}\s*\(", content):
            errors.append(f"Inherited JUnit test method missing: {method_name} in {src_path}")

    for _ws, rel_path, _tags, expected in node_entries:
        if expected != "PASS":
            errors.append(f"Manifest Node entry is not PASS: {rel_path} -> {expected}")
            continue
        file_path = repo_root / rel_path
        if not file_path.is_file():
            errors.append(f"Inherited Node test file missing: {file_path}")
            continue
        text = file_path.read_text(encoding="utf-8")
        if re.search(r"\btest\.skip\b|\{\s*skip\s*:\s*true\s*\}", text):
            errors.append(f"Skipped Node test detected in {file_path}")
    return errors


def _read_surefire(surefire_dir: pathlib.Path) -> dict[tuple[str, str], tuple[int, int, int]]:
    results: dict[tuple[str, str], tuple[int, int, int]] = {}
    for report in sorted(surefire_dir.glob("TEST-*.xml")):
        root = ET.parse(report).getroot()
        for tc in root.findall("testcase"):
            cls = tc.attrib.get("classname", "")
            name = tc.attrib.get("name", "").split("(", 1)[0]
            failed = 1 if tc.find("failure") is not None else 0
            errored = 1 if tc.find("error") is not None else 0
            skipped = 1 if tc.find("skipped") is not None else 0
            results[(cls, name)] = (failed, errored, skipped)
    return results


def verify_surefire(
    junit_entries: list[tuple[str, str, str, str]],
    surefire_dir: pathlib.Path,
    required_tags: tuple[str, ...] = (),
) -> list[str]:
    if not surefire_dir.is_dir():
        return [f"Missing Surefire directory: {surefire_dir}"]
    results = _read_surefire(surefire_dir)
    errors: list[str] = []
    for _mod, test_id, tags, _expected in junit_entries:
        if required_tags and not any(tag in tags for tag in required_tags):
            continue
        cls_name, method_part = test_id.split("#", 1)
        method_name = method_part.split("(", 1)[0]
        outcome = results.get((cls_name, method_name))
        if outcome is None:
            errors.append(f"Surefire did not execute manifest test: {cls_name}#{method_name}")
            continue
        failed, errored, skipped = outcome
        if failed or errored or skipped:
            errors.append(
                f"Manifest test failed/skipped: {cls_name}#{method_name} "
                f"(failed={failed}, errored={errored}, skipped={skipped})"
            )
    return errors


def read_jacoco_line_pct(jacoco_xml: pathlib.Path) -> float:
    root = ET.parse(jacoco_xml).getroot()
    for counter in root.findall("counter"):
        if counter.attrib.get("type") == "LINE":
            covered = int(counter.attrib["covered"])
            missed = int(counter.attrib["missed"])
            total = covered + missed
            return (100.0 * covered / total) if total else 0.0
    raise ValueError(f"Missing LINE counter in {jacoco_xml}")


def parse_gherkin_manifest(path: pathlib.Path) -> list[tuple[str, str, str, str]]:
    section: str | None = None
    gherkin_entries: list[tuple[str, str, str, str]] = []
    for raw in path.read_text(encoding="utf-8").splitlines():
        line = raw.strip()
        if not line or line.startswith("#"):
            continue
        if line.startswith("[") and line.endswith("]"):
            section = line[1:-1]
            continue
        if section == "gherkin_cucumber_acceptance_scenarios":
            parts = [p.strip() for p in line.split("|")]
            if len(parts) < 4:
                raise ValueError(f"Malformed Gherkin manifest entry: {line}")
            gherkin_entries.append((parts[0], parts[1], parts[2], parts[3]))
    return gherkin_entries


def verify_gherkin_sources(
    gherkin_entries: list[tuple[str, str, str, str]],
    repo_root: pathlib.Path,
) -> list[str]:
    errors: list[str] = []
    for _mod, feature_ref, tags, expected in gherkin_entries:
        if expected != "PASS":
            errors.append(f"Manifest Gherkin entry is not PASS: {feature_ref} -> {expected}")
            continue
        feat_rel = feature_ref.split("#", 1)[0]
        feat_path = repo_root / feat_rel
        if not feat_path.is_file() or not feat_rel.endswith(".feature"):
            errors.append(f"Gherkin feature file missing: {feat_path}")
            continue
        text = feat_path.read_text(encoding="utf-8")
        if re.search(r"@(?:skip|ignore|disabled|wip)\b", text):
            errors.append(f"Skipped/ignored Gherkin scenario tag in {feat_path}")
        for tag in [t.strip() for t in tags.split(",") if t.strip()]:
            if tag not in text:
                errors.append(f"Gherkin tag {tag} missing in {feat_path}")
    return errors


def parse_args(argv: list[str]) -> argparse.Namespace:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--manifest", required=True)
    parser.add_argument("--repo-root", default=".")
    parser.add_argument("--surefire-dir", default="")
    parser.add_argument("--cumulative-surefire-dir", default="")
    parser.add_argument("--jacoco-xml", default="")
    parser.add_argument("--source-only", action="store_true")
    return parser.parse_args(argv)


def main(argv: list[str] | None = None) -> int:
    args = parse_args(sys.argv[1:] if argv is None else argv)
    repo_root = pathlib.Path(args.repo_root).resolve()
    manifest_path = pathlib.Path(args.manifest)
    if not manifest_path.is_absolute():
        manifest_path = repo_root / manifest_path
    junit_entries, node_entries = parse_manifest(manifest_path)
    gherkin_entries = parse_gherkin_manifest(manifest_path)
    errors = verify_sources(junit_entries, node_entries, repo_root)
    errors.extend(verify_gherkin_sources(gherkin_entries, repo_root))

    if not args.source_only and args.surefire_dir:
        errors.extend(verify_surefire(junit_entries, pathlib.Path(args.surefire_dir)))
        cucumber_xml = pathlib.Path(args.surefire_dir) / "TEST-cucumber-opf-journeys.xml"
        if gherkin_entries and cucumber_xml.is_file():
            croot = ET.parse(cucumber_xml).getroot()
            for attr in ("failures", "errors", "skipped"):
                if int(croot.attrib.get(attr, "0")) > 0:
                    errors.append(f"Cucumber suite reported {attr}={croot.attrib.get(attr)} in {cucumber_xml.name}")
    if not args.source_only and args.cumulative_surefire_dir:
        errors.extend(
            verify_surefire(
                junit_entries,
                pathlib.Path(args.cumulative_surefire_dir),
                required_tags=("@OF-J1", "@OF-J2-REVOKE", "@OF-J2"),
            )
        )
    if args.jacoco_xml:
        pct = read_jacoco_line_pct(pathlib.Path(args.jacoco_xml))
        print(f"[cumulative-manifest] JaCoCo LINE={pct:.2f}%")
        if pct < 86.0:
            errors.append(f"JaCoCo LINE {pct:.2f}% below 86.00% gate")

    if errors:
        for err in errors:
            print(f"[cumulative-manifest] FAIL: {err}")
        return 1
    print(
        f"[cumulative-manifest] PASS junit={len(junit_entries)} node={len(node_entries)} "
        f"manifest={manifest_path.name}"
    )
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
