# OPF-24: V4 Portal Lockfile Security Remediation (`minimatch`, `js-yaml`, `browserslist`, `brace-expansion`)

- **Scope (`OPF_Agentive_Platform_V4`):** `presentation-layer/internal-hitl-dashboard` and `presentation-layer/developer-portal`.
- **Alerts Remediated:**
  - `minimatch` (`11.0.8`): alerts `#160`, `#158`, `#151`, `#98` (also bumps transitive `brace-expansion` to `5.1.4`, clearing high alerts `#105` and `#52`).
  - `js-yaml` (`4.3.3`): high alerts `#131`, `#123`, `#78`, `#70`.
  - `browserslist` (`4.29.6`): high alerts `#126`, `#73`.
- **Verification:** `scripts/test_portal_lockfile_sync.py` verifies `picomatch` (`4.0.7`), `cross-spawn >= 7.1.2`, `minimatch >= 11.0.8`, `js-yaml >= 4.3.2`, `browserslist >= 4.29.6`, and `brace-expansion >= 5.1.2` across portal lockfiles under `check_python_coverage.py --min-pct 85`.
