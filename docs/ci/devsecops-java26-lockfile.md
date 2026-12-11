# DevSecOps Java 26 and portal lockfiles

The DevSecOps workflow compiles with Temurin 26. Module poms target 21, so the previous Java 17 setup was below that target. 26 is the ADR-0012 line and is above the floor of 21.

`presentation-layer/developer-portal` and `presentation-layer/internal-hitl-dashboard` lockfiles were regenerated because `npm ci` rejected `picomatch@2.3.2` against `picomatch@4.0.7`.

Trivy is pinned to `aquasecurity/trivy-action` commit `ed142fd0673e97e23eac54620cfb913e5ce36c25` (v0.36.0). The tag `0.24.0` is not a published release.

The filesystem scan fails on HIGH and CRITICAL findings. Both Next.js apps are on `16.4.6`, with overrides for `nanoid` `3.3.18`, `postcss` `8.5.18`, `sharp` `0.35.5`, and `source-map-js` `1.2.2`, and locked `cross-spawn` `7.1.2` (remediating critical/high Dependabot alerts `#157`, `#159`, `#161`, `#162`, `#164`, `#165`). The Nebras MCP server uses `@modelcontextprotocol/sdk` `1.32.2`, with overrides for `body-parser` `2.4.0`, `cross-spawn` `7.1.2` (remediating `#163`), `fast-uri` `3.1.7`, `ip-address` `10.3.1`, `proxy-addr` `2.0.8`, and `zod` `4.6.7`. The secret-scan job checks out full history and has `pull-requests: read`.
