# mTLS Enforcement & CAAP / FAPI 2.0 Executable CI Controls

**Project:** OPF_Agentive_Platform_V4  
**Related Backlog:** [TODO.md](../TODO.md) (`OPF4-T01`) | [BACKLOG.md](../BACKLOG.md) (`OPF4-US-002`) | [API & AI Anatomy](api_and_ai_anatomy_v4.md)

---

## 1. End-to-End mTLS & FAPI 2.0 Security Boundary

Mutual TLS is enforced across both north-south API ingress (Kong API Gateway + Istio Ingress Gateway) and east-west service-to-service communication (Istio Service Mesh `PeerAuthentication: STRICT`), paired with runtime RFC 8705 certificate-bound token verification (`cnf.x5t#S256`) and RFC 9449 DPoP proof validation inside `identity-access/party-data-service`.

```mermaid
sequenceDiagram
    autonumber
    participant TPP as External TPP Client
    participant Kong as Kong API Gateway (North-South mTLS)
    participant Mesh as Istio Mesh Sidecar (STRICT mTLS / XFCC)
    participant PDS as party-data-service (Spring Security)

    TPP->>Kong: HTTPS (TLS 1.2+/1.3) + Client Cert + Bearer/DPoP JWT (cnf.x5t#S256)
    Kong->>Kong: mtls-auth (STRICT revocation, full chain, CA bundle) + rate-limiting
    Kong->>Mesh: Forward over ISTIO_MUTUAL + X-Client-Cert-Thumbprint / X-Forwarded-Client-Cert
    Mesh->>Mesh: PeerAuthentication STRICT + AuthorizationPolicy (SPIFFE principal check)
    Mesh->>PDS: Verified east-west mTLS request + XFCC SPIFFE URI & SHA-256 Hash
    PDS->>PDS: JwtClaimAuthorizationManager + MtlsCertificateBindingValidator (RFC 8705 cnf.x5t#S256)
    PDS->>PDS: DpopProofValidator (RFC 9449) & Fapi2JarmAndJweService (PKCE S256 / JARM / JWE)
    alt All CAAP / FAPI 2.0 checks pass
        PDS-->>TPP: 200 / 201 Regulated Response + W3C traceparent
    else Missing cert, thumbprint mismatch, untrusted SPIFFE, or invalid proof
        PDS-->>TPP: 401 / 403 Fail-Closed Rejection
    end
```

---

## 2. Declarative Infrastructure Controls

| Boundary | Artifact | Enforced Control |
| :--- | :--- | :--- |
| North-South API Gateway | [`infrastructure/sandbox/kong/kong.yml`](../infrastructure/sandbox/kong/kong.yml) | `mtls-auth` on `opf-party-data-service` (`/open-banking/v3.1/aisp/accounts`, `/souq/tpps`, `/internal/sca`) and `ai-cognitive-layer` (`/ai-intent`) with `revocation_check_mode: STRICT`, `allow_partial_chain: false`, `skip_consumer_lookup: false`, and HTTPS-only routes (`https_redirect_status_code: 426`). |
| Ingress Gateway TLS | [`infrastructure/openshift/04-istio-routing.yaml`](../infrastructure/openshift/04-istio-routing.yaml) | Port 443 `mode: MUTUAL` (`TLSV1_2`–`TLSV1_3`, Vault/Secret-backed `opf-gateway-mtls-credential`) and port 80 `httpsRedirect: true`. |
| East-West Mesh Policy | [`infrastructure/openshift/05-mtls-mesh-policy.yaml`](../infrastructure/openshift/05-mtls-mesh-policy.yaml) | Namespace-wide `PeerAuthentication` (`mode: STRICT`), `DestinationRule` (`mode: ISTIO_MUTUAL`), and `AuthorizationPolicy` restricting `party-data-service` to SPIFFE principals (`kong-gateway`, `cognitive-layer`, `mediator-layer`). |
| Runtime RFC 8705 Binding | [`MtlsCertificateBindingValidator.java`](../identity-access/party-data-service/src/main/java/com/xbank/opf/party/infrastructure/config/security/MtlsCertificateBindingValidator.java) | Constant-time `cnf.x5t#S256` thumbprint verification against servlet X.509 certificates, Kong `X-Client-Cert-Thumbprint`, Istio Envoy `X-Forwarded-Client-Cert` (with SPIFFE allowlist + hex-to-base64url conversion), and `X-SSL-Client-Cert`. Enforced via `JwtClaimAuthorizationManager` (`opf.security.require-mtls-header-binding=true` for regulated production). |

---

## 3. Executable CAAP / FAPI 2.0 CI Compliance Matrix

The `java-tdd` CI workflow (`mvn -q -f identity-access/party-data-service/pom.xml test`) executes both [`MtlsCertificateBindingValidatorTest.java`](../identity-access/party-data-service/src/test/java/com/xbank/opf/party/infrastructure/config/security/MtlsCertificateBindingValidatorTest.java) and [`CaapFapi2ExecutableComplianceCiTest.java`](../identity-access/party-data-service/src/test/java/com/xbank/opf/party/infrastructure/config/security/CaapFapi2ExecutableComplianceCiTest.java) on every pull request and branch build:

| Control ID | Standard Reference | Verified Behavior |
| :--- | :--- | :--- |
| `CAAP-FAPI2-01` | RFC 8705 / FAPI 2.0 | Rejects missing mTLS headers (403), mismatched `cnf.x5t#S256` thumbprints (403), and untrusted Istio SPIFFE principals (403); admits matching Kong thumbprint and trusted Istio XFCC headers (201). |
| `CAAP-FAPI2-02` | RFC 9449 / FAPI 2.0 | Verifies ES256 DPoP proof, `ath` SHA-256 access-token hash, `cnf.jkt` binding, and blocks `jti` replay (`DPOP_REPLAY_DETECTED`). |
| `CAAP-FAPI2-03` | RFC 7636 / JARM / JWE | Verifies PKCE S256 challenge/verifier, RS256 JARM signature/audience/expiry, and AES-256-GCM JWE authenticated encryption. |
| `CAAP-FAPI2-04` | CAAP Least Privilege | Verifies unauthenticated fail-closed (401) and TPP-to-internal cross-boundary rejection (403). |
| `CAAP-INFRA-01` | Kong Gateway Policy | Parses `kong.yml` and asserts `mtls-auth` (`STRICT`, full chain) and HTTPS-only routing across regulated services. |
| `CAAP-INFRA-02` | Istio Zero-Trust Mesh | Parses `01-namespace-mesh.yaml`, `04-istio-routing.yaml`, and `05-mtls-mesh-policy.yaml` and asserts `istio-injection: enabled`, `PeerAuthentication STRICT`, `DestinationRule ISTIO_MUTUAL`, `Gateway MUTUAL`, and `AuthorizationPolicy` SPIFFE allowlist. |
| `CAAP-CONTRACT-01` | OpenAPI 3.1 Contract | Parses `docs/api/opf-agentive-platform-v4-api-contract-v0.1.0-openapi-3.1.yaml` and asserts `MTLS` (`type: mutualTLS`), `OpenFinanceBearerAuth`, and `InternalBearerAuth` security schemes. |
