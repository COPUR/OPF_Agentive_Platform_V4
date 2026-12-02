# DevSecOps Java 26 and portal lockfiles

The DevSecOps workflow compiles with Temurin 26. Module poms target 21, so the previous Java 17 setup was below that target. 26 is the ADR-0012 line and is above the floor of 21.

`presentation-layer/developer-portal` and `presentation-layer/internal-hitl-dashboard` lockfiles were regenerated because `npm ci` rejected `picomatch@2.3.2` against `picomatch@4.0.7`.

Trivy is pinned to `aquasecurity/trivy-action` commit `ed142fd0673e97e23eac54620cfb913e5ce36c25` (v0.36.0). The tag `0.24.0` is not a published release.
