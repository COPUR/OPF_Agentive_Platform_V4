"""Contract and unit tests for the vendored shift-left CVE gate (scripts/security). Stdlib only:
python3 -m unittest discover -s scripts/security/tests -v"""
import importlib.util
import io
import json
import os
import pathlib
import re
import subprocess
import sys
import tempfile
import unittest
from unittest import mock

HERE = pathlib.Path(__file__).resolve().parent
SEC = HERE.parent
ROOT = SEC.parent.parent
spec = importlib.util.spec_from_file_location("shiftleft", SEC / "shiftleft.py")
S = importlib.util.module_from_spec(spec)
spec.loader.exec_module(S)

VALID_BASELINE_PREFIXES = ("trivy:", "osv:", "unpinned:", "foxguard:", "agent-config:", "misconfig:")


class VendoredShiftLeftContract(unittest.TestCase):
    def test_defaults_validate(self):
        c = S.load_config({})
        self.assertIn("CRITICAL", c["dep_block"])
        self.assertIn("HIGH", c["dep_block"])
        self.assertIn("CRITICAL", c["image_block"])

    def test_invalid_threshold_fails_closed(self):
        with self.assertRaises(S.ConfigError):
            S.load_config({"SHIFT_LEFT_DEP_BLOCK": "NOPE"})

    def test_load_config_validation_edges(self):
        with self.assertRaises(S.ConfigError):
            S.load_config({"SHIFT_LEFT_TIMEOUT": "abc"})
        with self.assertRaises(S.ConfigError):
            S.load_config({"SHIFT_LEFT_TIMEOUT": "0"})
        with self.assertRaises(S.ConfigError):
            S.load_config({"SHIFT_LEFT_OSV_RESOLVE": "maybe"})
        with self.assertRaises(S.ConfigError):
            S.load_config({"SHIFT_LEFT_IMAGES": "badformat"})
        with self.assertRaises(S.ConfigError):
            S.load_config({"SHIFT_LEFT_K8S_SCANNERS": "bogus"})
        with self.assertRaises(S.ConfigError):
            S.load_config({"SHIFT_LEFT_PREBUILD": "bash -c echo"})
        cfg = S.load_config({
            "SHIFT_LEFT_IMAGES": "app=ctx:ctx/Dockerfile",
            "SHIFT_LEFT_PREBUILD": "mvn -B package",
            "SHIFT_LEFT_K8S_PATHS": "k8s,deploy",
            "SHIFT_LEFT_K8S_SCANNERS": "misconfig,vuln",
        })
        self.assertEqual(cfg["images"], [{"name": "app", "context": "ctx", "dockerfile": "ctx/Dockerfile"}])
        self.assertEqual(cfg["prebuild_argv"], ["mvn", "-B", "package"])
        self.assertEqual(cfg["k8s_paths"], ["k8s", "deploy"])

    def test_init_script_is_the_single_config_source(self):
        init = (SEC / "shift-left-init.sh").read_text(encoding="utf-8")
        for key in S.DEFAULTS:
            self.assertRegex(init, r'"\$\{' + re.escape(key) + r':=')

    def test_init_script_config_matches_validator(self):
        out = subprocess.run(
            ["bash", "-c", ". scripts/security/shift-left-init.sh && python3 scripts/security/shiftleft.py config"],
            cwd=ROOT,
            capture_output=True,
            text=True,
            env={**os.environ, "SHIFT_LEFT_MAC_GUARD": "/nonexistent"},
        )
        self.assertEqual(out.returncode, 0, out.stderr[-400:])
        self.assertIn("dep_block", json.loads(out.stdout))

    def test_baseline_is_loadable_and_only_lists_known_findings(self):
        p = ROOT / ".security" / "cve-baseline.json"
        self.assertTrue(p.exists())
        raw = json.loads(p.read_text(encoding="utf-8"))
        self.assertEqual(raw.get("version"), 1)
        entries = raw.get("entries")
        self.assertIsInstance(entries, list)
        self.assertGreater(len(entries), 0)
        computed_counts = {}
        for entry in entries:
            self.assertTrue(
                entry["key"].startswith(VALID_BASELINE_PREFIXES),
                f"Unexpected baseline key prefix: {entry['key']}",
            )
            sev = entry["severity"]
            computed_counts[sev] = computed_counts.get(sev, 0) + 1
        self.assertEqual(raw.get("counts"), computed_counts)
        keys = S.load_baseline(p)
        self.assertEqual(keys, {e["key"] for e in entries})

    def test_new_finding_blocks_and_baselined_finding_does_not(self):
        f = [{"key": "osv:npm/x@1|GHSA-new", "severity": "CRITICAL"}]
        self.assertTrue(S.evaluate(f, ["CRITICAL"], set())["blocking"])
        self.assertFalse(S.evaluate(f, ["CRITICAL"], {"osv:npm/x@1|GHSA-new"})["blocking"])

    def test_runner_refuses_shell_strings(self):
        with self.assertRaises(TypeError):
            S._default_run("echo hi")

    def test_validate_argv_rejects_injection_and_shells(self):
        with self.assertRaises(TypeError):
            S.validate_argv([])
        with self.assertRaises(ValueError):
            S.validate_argv(["bad prog"])
        with self.assertRaises(ValueError):
            S.validate_argv(["/bin/true", "a\x00b"])
        for shell in ("sh", "/bin/bash", "env", "xargs", "eval"):
            with self.assertRaises(ValueError):
                S.validate_argv([shell, "-c", "id"])
        self.assertEqual(S.validate_argv(["/usr/bin/python3", "--version"]), ["/usr/bin/python3", "--version"])

    def test_default_run_executes_and_handles_timeout(self):
        rc, out, _ = S._default_run([sys.executable, "-c", "print('ok')"], timeout=10)
        self.assertEqual(rc, 0)
        self.assertEqual(out.strip(), "ok")
        with self.assertRaises(subprocess.TimeoutExpired):
            S._default_run([sys.executable, "-c", "import time; time.sleep(5)"], timeout=0.1)

    def test_default_guard_missing_json_and_unparsed(self):
        c = S.load_config({"SHIFT_LEFT_MAC_GUARD": "/nonexistent-guard-path"})
        self.assertTrue(S._default_guard(c)["ok"])
        with tempfile.TemporaryDirectory() as d:
            good = pathlib.Path(d, "guard_ok.py")
            good.write_text("#!/usr/bin/env python3\nprint('{\"ok\": false, \"reason\": \"busy\"}')\n", encoding="utf-8")
            good.chmod(0o755)
            self.assertFalse(S._default_guard({**c, "mac_guard": str(good)})["ok"])
            bad = pathlib.Path(d, "guard_bad.py")
            bad.write_text("#!/usr/bin/env python3\nprint('not-json')\n", encoding="utf-8")
            bad.chmod(0o755)
            res = S._default_guard({**c, "mac_guard": str(bad)})
            self.assertTrue(res["ok"])
            self.assertEqual(res["reason"], "unparsed")

    def test_mask_and_severities(self):
        fake_gh = "ghp_" + "x" * 24
        fake_aws = "AKIA" + "0" * 16
        fake_kv = "api_" + "key=myval"
        sample = f"{fake_gh} {fake_aws} {fake_kv}"
        masked = S.mask(sample)
        self.assertNotIn("x" * 24, masked)
        self.assertNotIn(fake_aws, masked)
        self.assertNotIn("myval", masked)
        self.assertEqual(S.severity_from_score("9.8"), "CRITICAL")
        self.assertEqual(S.severity_from_score(7.5), "HIGH")
        self.assertEqual(S.severity_from_score(5.0), "MEDIUM")
        self.assertEqual(S.severity_from_score(2.0), "LOW")
        self.assertEqual(S.severity_from_score(0), "UNKNOWN")
        self.assertEqual(S.severity_from_score("bad"), "UNKNOWN")
        self.assertEqual(S._norm_sev("moderate"), "MEDIUM")
        self.assertEqual(S._norm_sev("bogus"), "UNKNOWN")
        self.assertEqual(S._worst([]), "UNKNOWN")
        self.assertEqual(S._worst(["LOW", "HIGH"]), "HIGH")

    def test_parse_osv_scores_fallback_and_errors(self):
        self.assertEqual(S.parse_osv("   "), [])
        with self.assertRaises(ValueError):
            S.parse_osv("{bad-json")
        payload = {
            "results": [
                {
                    "source": {"path": "/repo/package-lock.json"},
                    "packages": [
                        {
                            "package": {"ecosystem": "npm", "name": "foo", "version": "1.2.3"},
                            "vulnerabilities": [
                                {"id": "CVE-2026-0001", "database_specific": {"severity": "MODERATE"}},
                                {"id": "GHSA-aaaa-bbbb-cccc", "database_specific": {"severity": "HIGH"}},
                            ],
                            "groups": [
                                {"ids": ["CVE-2026-0001", "GHSA-aaaa-bbbb-cccc"], "max_severity": ""},
                                {"ids": ["CVE-2026-9999"], "max_severity": "9.1"},
                            ],
                        }
                    ],
                }
            ]
        }
        findings = S.parse_osv(json.dumps(payload))
        self.assertEqual(len(findings), 2)
        self.assertEqual(findings[0]["key"], "osv:npm/foo@1.2.3|GHSA-aaaa-bbbb-cccc")
        self.assertEqual(findings[0]["severity"], "HIGH")
        self.assertEqual(findings[1]["key"], "osv:npm/foo@1.2.3|CVE-2026-9999")
        self.assertEqual(findings[1]["severity"], "CRITICAL")

    def test_write_baseline_merges_and_sorts_without_dropping_prior_entries(self):
        with tempfile.TemporaryDirectory() as d:
            bp = pathlib.Path(d, "sub", "cve-baseline.json")
            self.assertEqual(S.load_baseline(bp), set())
            n1 = S.write_baseline(
                bp,
                [{"key": "osv:npm/a@1|GHSA-1", "severity": "HIGH"}],
                "first",
            )
            self.assertEqual(n1, 1)
            n2 = S.write_baseline(
                bp,
                [
                    {"key": "osv:npm/a@1|GHSA-1", "severity": "LOW"},
                    {"key": "trivy:lib@1|CVE-1", "severity": "CRITICAL"},
                ],
                "second",
            )
            self.assertEqual(n2, 2)
            doc = json.loads(bp.read_text(encoding="utf-8"))
            self.assertEqual([e["key"] for e in doc["entries"]], ["trivy:lib@1|CVE-1", "osv:npm/a@1|GHSA-1"])
            self.assertEqual(doc["entries"][1]["severity"], "HIGH")
            self.assertEqual(doc["counts"], {"CRITICAL": 1, "HIGH": 1})

    def test_lockfiles_osv_scan_lockfile_for_and_precheck(self):
        c = S.load_config({})
        self.assertEqual(S.osv_scan(".", [], c), [])
        self.assertEqual(S.osv_scan(".", ["package-lock.json"], c, run=lambda *a, **kw: (128, "", "")), [])
        with self.assertRaises(S.ScanError):
            S.osv_scan(".", ["package-lock.json"], c, run=lambda *a, **kw: (2, "", "boom"))
        seen_cmd = []

        def ok_run(cmd, **kw):
            seen_cmd.extend(cmd)
            return 0, "{}", ""

        S.osv_scan(".", ["pom.xml"], {**c, "osv_resolve": True}, run=ok_run)
        self.assertNotIn("--no-resolve", seen_cmd)

        for eco, pkg, ver, expected_file in (
            ("npm", "zod", "4.6.7", "package-lock.json"),
            ("pypi", "requests", "2.32.3", "requirements.txt"),
            ("go", "github.com/pkg/errors", "0.9.1", "go.mod"),
            ("maven", "com.google.guava:guava", "33.8.0-jre", "gradle.lockfile"),
            ("cargo", "serde", "1.0.210", "Cargo.lock"),
        ):
            fname, body = S.lockfile_for(eco, pkg, ver)
            self.assertEqual(fname, expected_file)
            self.assertTrue(body)
        with self.assertRaises(ValueError):
            S.lockfile_for("npm", "", "1.0")
        with self.assertRaises(ValueError):
            S.lockfile_for("maven", "no-colon", "1.0")
        with self.assertRaises(ValueError):
            S.lockfile_for("ruby", "rails", "7.0")

        osv_out = json.dumps({
            "results": [{
                "source": {"path": "package-lock.json"},
                "packages": [{
                    "package": {"ecosystem": "npm", "name": "bad", "version": "1.0.0"},
                    "vulnerabilities": [],
                    "groups": [{"ids": ["GHSA-1111"], "max_severity": "9.5"}],
                }],
            }]
        })
        res = S.precheck("npm", "bad", "1.0.0", c, run=lambda *a, **kw: (1, osv_out, ""))
        self.assertEqual(res["verdict"], "block")

    def test_gitleaks_parse_prepush_introduced_and_prepush(self):
        c = S.load_config({})
        self.assertEqual(S.gitleaks_range(".", "a..b", c, run=lambda *a, **kw: (0, "", ""))["leaks"], 0)
        with self.assertRaises(S.ScanError):
            S.gitleaks_range(".", "a..b", c, run=lambda *a, **kw: (1, "", "err"))

        def leak_run(cmd, **kw):
            rep = cmd[cmd.index("--report-path") + 1]
            pathlib.Path(rep).write_text(json.dumps([{"RuleID": "generic-api-key", "File": "a.txt"}]), encoding="utf-8")
            return 2, "", ""

        gl = S.gitleaks_range(".", "a..b", c, run=leak_run)
        self.assertEqual(gl["leaks"], 1)
        self.assertEqual(gl["rules"], ["generic-api-key@a.txt"])

        zero = "0" * 40
        stdin_txt = f"refs/heads/f {'a'*40} refs/heads/f {zero}\nrefs/heads/d {zero} refs/heads/d {'b'*40}\nrefs/heads/m {'c'*40} refs/heads/m {'d'*40}\n"
        self.assertEqual(S.parse_prepush(stdin_txt), [f"{'a'*40} --not --remotes", f"{'d'*40}..{'c'*40}"])
        self.assertEqual(S.parse_pushes(stdin_txt), [(None, "a" * 40), ("d" * 40, "c" * 40)])

        with tempfile.TemporaryDirectory() as d:
            repo = pathlib.Path(d)
            subprocess.run(["git", "init", "-q", "-b", "main"], cwd=repo, check=True)
            subprocess.run(["git", "config", "user.name", "Test"], cwd=repo, check=True)
            subprocess.run(["git", "config", "user.email", "test@example.com"], cwd=repo, check=True)
            (repo / "requirements.txt").write_text("oldpkg==1.0.0\n", encoding="utf-8")
            subprocess.run(["git", "add", "requirements.txt"], cwd=repo, check=True)
            subprocess.run(["git", "commit", "-q", "-m", "base"], cwd=repo, check=True)
            base_sha = subprocess.check_output(["git", "rev-parse", "HEAD"], cwd=repo, text=True).strip()
            (repo / "requirements.txt").write_text("oldpkg==1.0.0\nnewpkg==2.0.0\n", encoding="utf-8")
            subprocess.run(["git", "add", "requirements.txt"], cwd=repo, check=True)
            subprocess.run(["git", "commit", "-q", "-m", "add newpkg"], cwd=repo, check=True)
            head_sha = subprocess.check_output(["git", "rev-parse", "HEAD"], cwd=repo, text=True).strip()

            def fake_scan(cmd, cwd=None, **kw):
                if cmd[0] == c["bins"]["gitleaks"]:
                    return 0, "", ""
                body = pathlib.Path(cwd, "requirements.txt").read_text(encoding="utf-8")
                pkgs = []
                if "oldpkg==1.0.0" in body:
                    pkgs.append({
                        "package": {"ecosystem": "PyPI", "name": "oldpkg", "version": "1.0.0"},
                        "vulnerabilities": [],
                        "groups": [{"ids": ["GHSA-old"], "max_severity": "8.0"}],
                    })
                if "newpkg==2.0.0" in body:
                    pkgs.append({
                        "package": {"ecosystem": "PyPI", "name": "newpkg", "version": "2.0.0"},
                        "vulnerabilities": [],
                        "groups": [{"ids": ["GHSA-new"], "max_severity": "9.1"}],
                    })
                return 1, json.dumps({"results": [{"source": {"path": "requirements.txt"}, "packages": pkgs}]}), ""

            intro = S._introduced(repo, [(base_sha, head_sha)], c, fake_scan)
            self.assertEqual([f["id"] for f in intro], ["GHSA-new"])
            pp = S.prepush(repo, f"refs/heads/main {head_sha} refs/heads/main {base_sha}\n", c, fake_scan)
            self.assertEqual(pp["verdict"], "block")
            self.assertEqual(pp["dep_mode"], "introduced-by-push")
            self.assertIsNone(S._introduced(repo, [(None, head_sha)], c, fake_scan))
            pp_fallback = S.prepush(repo, f"refs/heads/main {head_sha} refs/heads/main {zero}\n", c, fake_scan)
            self.assertEqual(pp_fallback["dep_mode"], "worktree-vs-baseline")

    def test_dockerfile_bases_handles_from_stage_without_as(self):
        df = """
        ARG BASE=node:22-alpine@sha256:1111111111111111111111111111111111111111111111111111111111111111
        FROM ${BASE} AS builder
        FROM builder
        FROM builder AS runtime
        FROM runtime
        FROM scratch
        FROM ubuntu:24.04
        """
        bases = S.dockerfile_bases(df)
        self.assertEqual(len(bases), 3)
        self.assertTrue(bases[0]["pinned"])
        self.assertEqual(bases[1]["image"], "scratch")
        self.assertFalse(bases[2]["pinned"])
        self.assertFalse(bases[2]["minimal"])

        with tempfile.TemporaryDirectory() as d:
            pathlib.Path(d, "Dockerfile").write_text(df, encoding="utf-8")
            chk = S.check_images(d, set())
            self.assertEqual(chk["verdict"], "block")
            self.assertEqual(chk["unpinned_new"], ["unpinned:Dockerfile:ubuntu:24.04"])

    def test_parse_trivy_includes_namespace_kind_name_for_k8s_resources(self):
        self.assertEqual(S.parse_trivy("  "), [])
        with self.assertRaises(ValueError):
            S.parse_trivy("[]")
        k8s_report = {
            "Results": [
                {
                    "Target": "app-image",
                    "Vulnerabilities": [{"PkgName": "openssl", "InstalledVersion": "3.0", "VulnerabilityID": "CVE-2026-1", "Severity": "CRITICAL"}],
                    "Misconfigurations": [
                        {"ID": "DS001", "Status": "PASS", "Severity": "HIGH"},
                        {"ID": "DS002", "Status": "FAIL", "Severity": "HIGH"},
                    ],
                }
            ],
            "Resources": [
                {
                    "Namespace": "payments",
                    "Kind": "Deployment",
                    "Name": "mediator",
                    "Results": [
                        {
                            "Target": "Deployment/mediator",
                            "Vulnerabilities": [{"PkgName": "curl", "InstalledVersion": "8.0", "VulnerabilityID": "CVE-2026-2", "Severity": "HIGH"}],
                            "Misconfigurations": [{"ID": "KSV012", "Status": "FAIL", "Severity": "CRITICAL"}],
                        }
                    ],
                }
            ],
        }
        parsed = S.parse_trivy(json.dumps(k8s_report))
        keys = {f["key"] for f in parsed}
        self.assertIn("trivy:openssl@3.0|CVE-2026-1", keys)
        self.assertIn("misconfig:app-image|DS002", keys)
        self.assertNotIn("misconfig:app-image|DS001", keys)
        self.assertIn("trivy:payments/Deployment/mediator|curl@8.0|CVE-2026-2", keys)
        self.assertIn("misconfig:payments/Deployment/mediator|KSV012", keys)

    def test_image_scan_fails_closed_on_sbom_failure_and_cleans_up_image(self):
        c = S.load_config({})
        self.assertEqual(S.image_scan(".", c, set(), "sbom")["verdict"], "skipped")
        c_img = S.load_config({"SHIFT_LEFT_IMAGES": "app=ctx:ctx/Dockerfile", "SHIFT_LEFT_PREBUILD": "mvn package"})
        with self.assertRaises(S.ScanError):
            S.image_scan(".", c_img, set(), "sbom", run=lambda *a, **kw: (1, "", "prebuild fail"))

        # SBOM generation returns non-zero -> must fail closed AND still remove docker image
        with tempfile.TemporaryDirectory() as d:
            calls = []

            def fail_sbom(cmd, **kw):
                calls.append(cmd)
                if cmd[:2] == ["mvn", "package"]:
                    return 0, "", ""
                if cmd[:2] == ["docker", "build"]:
                    return 0, "", ""
                if "--format" in cmd and "json" in cmd:
                    return 0, "{}", ""
                if "--format" in cmd and "cyclonedx" in cmd:
                    return 1, "", "sbom failed"
                return 0, "", ""

            with self.assertRaises(S.ScanError):
                S.image_scan(d, c_img, set(), pathlib.Path(d, "sbom"), run=fail_sbom)
            self.assertTrue(any(cmd[:3] == ["docker", "image", "rm"] for cmd in calls))

        # Corrupt CycloneDX JSON must also fail closed
        with tempfile.TemporaryDirectory() as d:
            def bad_sbom_json(cmd, **kw):
                if "--format" in cmd and "cyclonedx" in cmd:
                    out_p = pathlib.Path(cmd[cmd.index("--output") + 1])
                    out_p.write_text("{truncated", encoding="utf-8")
                if "--format" in cmd and "json" in cmd:
                    return 0, "{}", ""
                return 0, "", ""

            with self.assertRaises(S.ScanError):
                S.image_scan(d, c_img, set(), pathlib.Path(d, "sbom"), run=bad_sbom_json)

        # Non-object CycloneDX JSON must fail closed
        with tempfile.TemporaryDirectory() as d:
            def list_sbom_json(cmd, **kw):
                if "--format" in cmd and "cyclonedx" in cmd:
                    out_p = pathlib.Path(cmd[cmd.index("--output") + 1])
                    out_p.write_text("[]", encoding="utf-8")
                if "--format" in cmd and "json" in cmd:
                    return 0, "{}", ""
                return 0, "", ""

            with self.assertRaises(S.ScanError):
                S.image_scan(d, c_img, set(), pathlib.Path(d, "sbom"), run=list_sbom_json)

        # Happy path writes non-empty SBOM and passes
        with tempfile.TemporaryDirectory() as d:
            def ok_sbom(cmd, **kw):
                if "--format" in cmd and "cyclonedx" in cmd:
                    out_p = pathlib.Path(cmd[cmd.index("--output") + 1])
                    out_p.write_text('{"bomFormat": "CycloneDX"}', encoding="utf-8")
                if "--format" in cmd and "json" in cmd:
                    return 0, "{}", ""
                return 0, "", ""

            res = S.image_scan(d, c_img, set(), pathlib.Path(d, "sbom"), run=ok_sbom)
            self.assertEqual(res["verdict"], "pass")
            self.assertEqual(len(res["sboms"]), 1)

    def test_zerosec_diff_preserves_dot_paths_and_handles_null_findings(self):
        c = S.load_config({})

        def null_run(cmd, **kw):
            return 0, '{"findings": null}', ""

        res_null = S.zerosec_diff(".", "HEAD~1", c, set(), run=null_run)
        self.assertEqual(res_null["verdict"], "pass")

        def dotpath_run(cmd, **kw):
            if cmd[0] == "foxguard":
                return 1, json.dumps({"findings": [{"rule_id": "FG-1", "file": "./.github/workflows/ci.yml", "severity": "CRITICAL", "line": 4}]}), ""
            return 1, json.dumps({"findings": [{"ruleId": "AC-1", "file": "./.agents/config.yml", "severity": "HIGH"}]}), ""

        res_dot = S.zerosec_diff(".", "HEAD~1", c, set(), run=dotpath_run)
        self.assertEqual(res_dot["verdict"], "block")
        blocking_keys = {f["key"] for f in res_dot["blocking"]}
        self.assertIn("foxguard:FG-1@.github/workflows/ci.yml", blocking_keys)
        self.assertIn("agent-config:AC-1@.agents/config.yml", blocking_keys)

        with self.assertRaises(S.ScanError):
            S.zerosec_diff(".", "HEAD~1", c, set(), run=lambda *a, **kw: (2, "", "fg err"))

    def test_kind_gate_records_kompose_failure_and_tears_down_cluster(self):
        c = S.load_config({})
        with tempfile.TemporaryDirectory() as d:
            self.assertEqual(S.kind_gate(d, c)["state"], "skipped")
            pathlib.Path(d, "ns.yaml").write_text("apiVersion: v1\nkind: Namespace\nmetadata:\n  name: demo\n", encoding="utf-8")
            pathlib.Path(d, "docker-compose.yml").write_text("services:\n  app:\n    image: alpine\n", encoding="utf-8")
            chart_dir = pathlib.Path(d, "charts", "demo")
            chart_dir.mkdir(parents=True)
            (chart_dir / "Chart.yaml").write_text("apiVersion: v2\nname: demo\n", encoding="utf-8")

            deferred = S.kind_gate(d, c, guard=lambda: {"ok": False, "reason": "high mem"})
            self.assertEqual(deferred["state"], "deferred")

            deleted = []

            def run_kompose_fail(cmd, **kw):
                if cmd[:2] == ["kind", "create"]:
                    return 0, "", ""
                if cmd[:2] == ["kind", "delete"]:
                    deleted.append(cmd)
                    return 0, "", ""
                if cmd[:2] == ["trivy", "k8s"]:
                    rep = cmd[cmd.index("--output") + 1]
                    pathlib.Path(rep).write_text("{}", encoding="utf-8")
                    return 0, "", ""
                if cmd[:2] == ["helm", "template"]:
                    return 0, "", ""
                if cmd[:2] == ["kompose", "convert"]:
                    return 1, "", "kompose parse failed"
                return 0, "", ""

            with mock.patch("shutil.which", return_value="/usr/local/bin/kompose"):
                res = S.kind_gate(d, c, run=run_kompose_fail, guard=lambda: {"ok": True}, baseline=set())
            self.assertEqual(res["state"], "incomplete")
            self.assertTrue(any(item["file"] == "docker-compose.yml" for item in res["apply_failed"]))
            self.assertEqual(len(deleted), 1)
            self.assertEqual(S._verdict_code(res["state"]), 2)

    def test_main_cli_and_fail_closed_exit_2_on_timeout_and_keyerror(self):
        buf = io.StringIO()
        with mock.patch("sys.stdout", buf):
            self.assertEqual(S.main(["config"], env={}), 0)
        self.assertIn("dep_block", json.loads(buf.getvalue()))

        def raise_timeout(*a, **kw):
            raise subprocess.TimeoutExpired(cmd=["osv-scanner"], timeout=10)

        def raise_keyerror(*a, **kw):
            return 0, '{"results": [{"packages": [{"package": {}, "groups": [{"ids": ["GHSA-1"]}]}]}]}', ""

        with tempfile.TemporaryDirectory() as d:
            pathlib.Path(d, "requirements.txt").write_text("flask==3.0.0\n", encoding="utf-8")
            with mock.patch("sys.stdout", io.StringIO()):
                self.assertEqual(S.main(["lockscan", d], run=raise_timeout, env={}), 2)
                self.assertEqual(S.main(["lockscan", d], run=raise_keyerror, env={}), 2)
                self.assertEqual(S.main(["images", d], env={}), 0)
                self.assertEqual(S.main(["secrets", d, "HEAD~1..HEAD"], run=lambda *a, **kw: (0, "", ""), env={}), 0)
                self.assertEqual(S.main(["zerosec", d, "HEAD~1"], run=lambda *a, **kw: (0, '{"findings": null}', ""), env={}), 0)
                self.assertEqual(S.main(["kind-gate", d], env={}), 0)
                self.assertEqual(S.main(["image-scan", d], env={}), 0)
                trivy_file = pathlib.Path(d, "trivy.json")
                trivy_file.write_text("{}", encoding="utf-8")
                self.assertEqual(S.main(["trivy-eval", str(trivy_file), "--kind", "image", "--root", d], env={}), 0)
                self.assertEqual(
                    S.main(["baseline", d, "--note", "test", "--trivy", str(trivy_file)], run=lambda *a, **kw: (0, "{}", ""), env={}),
                    0,
                )

    def test_install_tools_and_workflow_hardening_contracts(self):
        install_sh = (SEC / "install-tools.sh").read_text(encoding="utf-8")
        self.assertNotIn("eval ", install_sh)
        self.assertIn("--max-time", install_sh)
        self.assertIn("sha256sum -c -", install_sh)

        wf = (ROOT / ".github" / "workflows" / "shift-left-cve.yml").read_text(encoding="utf-8")
        self.assertIn(
            "runs-on: ${{ github.event.repository.private && fromJSON('[\"self-hosted\",\"linux\",\"copur-free\"]') || 'ubuntu-latest' }}",
            wf,
        )
        self.assertNotIn("runs-on: ubuntu-latest", wf)
        self.assertNotIn("@v4", wf)
        self.assertNotIn("github.run_id", wf)
        self.assertEqual(wf.count("if-no-files-found: error"), 2)
        self.assertIn("check_python_coverage.py", wf)

    def test_baseline_non_dict_fails_closed_and_osv_empty_ids_skipped_and_strict_anonymity(self):
        with tempfile.TemporaryDirectory() as d:
            bad_bp = pathlib.Path(d, "bad.json")
            bad_bp.write_text("[]", encoding="utf-8")
            with self.assertRaises(ValueError):
                S.load_baseline(bad_bp)

        empty_grp = json.dumps({
            "results": [{
                "source": {"path": "package-lock.json"},
                "packages": [{
                    "package": {"ecosystem": "npm", "name": "a", "version": "1.0.0"},
                    "vulnerabilities": [],
                    "groups": [{"ids": []}],
                }],
            }]
        })
        self.assertEqual(S.parse_osv(empty_grp), [])
        self.assertTrue(S._default_guard(S.load_config({}))["ok"])

        for rel in (
            ".github/workflows/shift-left-cve.yml",
            "scripts/security/install-tools.sh",
            "scripts/security/shift-left-init.sh",
            "scripts/security/shiftleft.py",
        ):
            txt = (ROOT / rel).read_text(encoding="utf-8")
            for forbidden in ("grok-handover", "Dubai", "Istanbul"):
                self.assertNotIn(forbidden, txt, f"{rel} must not contain '{forbidden}'")
            self.assertIsNone(re.search(r"\bAli\b", txt), f"{rel} must use 'owner' instead of personal names")


if __name__ == "__main__":
    unittest.main()
