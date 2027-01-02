# ADR-0016: Mandatory Nebras API Hub Egress IP Allowlisting & Ozone Connect Security Validation

- **Status:** Accepted
- **Date:** 2027-01-01
- **Owner and Approvers:** OPF Chief, Business Architect, Technology Architect, Security Architect (Human Accountable at Gate A & Gate B)
- **Card / Traceability:** `OPF-141` (`UC-OPF-BACKLOG` / `OPF-FS-BACKLOG` / `OPF-F-141`, Inventory `OF-OC-IP-ALLOWLIST`)

## Context

On 28 Dec 2026, Nebras Open Finance updated the UAE Open Finance community standards (API Hub v2.1 and v2.2-rc2, commit `8e9578e588b8188f4dbeba29dba0fce8daa6eb47`) to require every LFI to enforce a mandatory IP allowlist in front of its **Ozone Connect Base URL**:
1. External connections are accepted **only** from the published Nebras API Hub egress IP for that environment (`20.233.146.165` in pre-production, `20.233.220.125` in production); all other external addresses are blocked.
2. The allowlist covers the entire Ozone Connect Base URL across all hostnames, IPs, and ports, and evaluates the **real peer source IP** — never `X-Forwarded-For`, `X-Real-IP`, or other caller-controlled headers.
3. Where an edge gateway, WAF, or ingress controller enforces the allowlist, the origin service must not be directly reachable from external callers.
4. The IP allowlist operates **in addition to** inbound mTLS (`PeerAuthentication: STRICT` / RFC 8705) and FAPI 2.0 application-layer authorization, plus recommended defence-in-depth API Hub identity pinning (C4 client certificate DN or JWT subject).
5. Production Security Validation (penetration testing) verifies four mandatory rejection cases:
   - **Test 1 (`SEC-VAL-01`):** Non-allowlisted external IP is blocked even when presenting a valid Trust Framework certificate.
   - **Test 2 (`SEC-VAL-02`):** Temporarily allowlisted pen-tester IP without an mTLS client certificate is rejected.
   - **Test 3 (`SEC-VAL-03`):** Temporarily allowlisted pen-tester IP calling the connectivity-check endpoint without mTLS is rejected.
   - **Test 4 (`SEC-VAL-04`):** Temporarily allowlisted pen-tester IP calling an unmapped/unknown path under the Base URL fails closed without leaking origin state.

## Options Considered

1. **Edge-only declarative allowlisting (Kong / Istio only):** Fast at L4/L7 ingress, but provides no application-layer defence-in-depth if misconfigured, no single validated Spring Boot startup guard, and no executable in-service Security Validation evidence harness.
2. **Application-only servlet filter without edge gateway rules:** Violates the requirement to block non-allowlisted connections at the edge perimeter and leaves Kong/Istio ingress wide open to TLS handshake exhaustion.
3. **Layered Defence-in-Depth (Chosen — Edge Gateway + Mesh Origin Isolation + Validated Spring Security Edge Filter + Idempotent Security Validation Harness):**
   - **Edge Perimeter:** Kong `ip-restriction` (`20.233.146.165/32`, `20.233.220.125/32`) and Istio Ingress `AuthorizationPolicy` (`opf-ozone-connect-api-hub-ip-allowlist` using Envoy real peer `remoteIpBlocks`) block non-allowlisted external connections before routing.
   - **Origin Isolation:** Kubernetes `NetworkPolicy` (`default-deny-all` + `party-data-service-netpol`) and Istio `PeerAuthentication: STRICT` + SPIFFE `AuthorizationPolicy` ensure `party-data-service` cannot be reached directly bypassing Kong/Istio ingress.
   - **Application Filter & Single Validated Config Loader:** `PartyModuleProperties.OzoneConnect` validates environment-specific `/32` host IPv4 entries at startup (failing fast via `BindValidationException` on blank, malformed, wildcard `0.0.0.0/0`, or wrong-environment egress IPs). `OzoneConnectIpAllowlistFilter` runs ahead of `BearerTokenAuthenticationFilter`, inspects `request.getRemoteAddr()` exclusively, audits `X-Forwarded-For` spoofing attempts, verifies edge gateway SPIFFE attestation and API Hub C4 identity pinning, and appends every decision to an append-only SHA-256 hash-chained ledger.

## Decision

Adopt **Option 3 (Layered Defence-in-Depth)** across `infrastructure/sandbox/kong/kong.yml`, `infrastructure/openshift/05-mtls-mesh-policy.yaml`, and `identity-access/party-data-service`, gated behind feature flag `opf.ozone-connect.enabled` (`OPF_OZONE_CONNECT_ALLOWLIST_ENABLED`) for staged rollout (`1% -> 10% -> 100%`) with instant env-driven rollback.

## Consequences

- **Positive:** Satisfies Nebras 28 Dec 2026 Ozone Connect network access and Security Validation standards across v2.1 and v2.2-rc2; prevents `X-Forwarded-For` spoofing and direct-to-origin bypass; produces deterministic, idempotent, tamper-evident SHA-256 pen-test audit packs.
- **Trade-offs:** Pen-test windows for tests 2–4 require explicitly configuring `opf.ozone-connect.temporary-tester-ips` through the validated environment config and removing the temporary IP after certification.

## Security, Compliance, Resilience, and Data Impacts

- **Security & Compliance:** Enforces CBUAE/Nebras Ozone Connect egress IP allowlisting, RFC 8705 mTLS binding, API Hub C4 subject pinning, and RBAC (`INTERNAL_OPERATOR` / `LFI` / `AGENT_FTE` on `/internal/sca/ozone-connect/**`). Zero raw secrets or PII are persisted in audit entries.
- **Resilience & I/O Budgets:** O(1) in-memory `Set` lookup on hot path (`< 1 ms`), zero filesystem or network I/O during filter evaluation, bounded audit queries (`max-audit-items <= 500`).

## Test and CI Evidence

- Gherkin feature: [`features/backlog/opf_141.feature`](../../features/backlog/opf_141.feature)
- Executable BDD runner & steps: `Opf141OzoneConnectAllowlistCucumberRunnerTest`, `Opf141OzoneConnectAllowlistStepDefinitions`
- Unit, concurrency, I/O budget & config fail-fast tests: `OzoneConnectNetworkPolicyServiceTest`
- WebMvc HTTP filter chain & IaC compliance tests: `OzoneConnectIpAllowlistWebMvcTest`

## Documentation and Traceability Links

- [HLD](../hld_document_v4.md) | [LLD](../lld_document_v4.md) | [mTLS & CAAP Controls](../mtls_caap_fapi2_controls_v4.md)
- [STRIDE Threat Model](../security/stride-threat-model-v4.md)
- [OpenAPI 3.1 Contract](../api/opf-agentive-platform-v4-api-contract-v0.1.0-openapi-3.1.yaml)
- [OPF-141 AIDLC & CI Evidence](../ci/opf-141-ozone-connect-ip-allowlist-security-validation-v4.md)
