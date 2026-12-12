# Cross-Gateway & Microservice Identity Separation Controls

**Project:** OPF_Agentive_Platform_V4  
**Related Backlog:** [TODO.md](../TODO.md) (`OPF4-T02` / `OPF-7`) | [BACKLOG.md](../BACKLOG.md) (Epic `#1`) | [mTLS & CAAP/FAPI 2.0 Controls](mtls_caap_fapi2_controls_v4.md) | [API & AI Anatomy](api_and_ai_anatomy_v4.md)

---

## 1. Five-Family Identity Separation Architecture

OPF V4 enforces strict separation across five canonical identity families—**`TPP`**, **`LFI`**, **`CUSTOMER`**, **`INTERNAL_OPERATOR`**, and **`AGENT_FTE`**—at every north-south gateway, east-west service-mesh sidecar, HTTP resource boundary, and domain orchestration layer.

```mermaid
flowchart LR
    subgraph Callers["Canonical OPF V4 Identity Families"]
        TPP["TPP (External Regulated App)"]
        CUST["CUSTOMER (SCA / Consented User)"]
        LFI["LFI (Licensed Financial Institution)"]
        OP["INTERNAL_OPERATOR (Human HITL / Admin)"]
        FTE["AGENT_FTE (Bounded AI Workforce)"]
    end

    subgraph Ingress["North-South & Mesh Policies"]
        KONG["Kong API Gateway\n(mtls-auth STRICT + route ACL consumer groups)"]
        ISTIO["Istio Service Mesh\n(RequestAuthentication + per-service AuthorizationPolicy)"]
    end

    subgraph Services["Service Runtime Enforcement"]
        PDS["party-data-service\n(ApiSecurityConfig + JwtClaimAuthorizationManager)"]
        COG["cognitive-layer\n(CognitiveIdentitySeparationFilter)"]
        ACL["anti-corruption-layer\n(AclIdentitySeparationFilter)"]
        AIP["ai-patterns\n(FteIdentitySeparationFilter + HITL SoD)"]
        MED["mediator-layer\n(MediatorIdentityPolicy)"]
    end

    TPP --> KONG
    CUST --> KONG
    LFI --> KONG
    OP --> KONG
    FTE --> KONG

    KONG --> ISTIO
    ISTIO --> PDS
    ISTIO --> COG
    ISTIO --> ACL
    ISTIO --> AIP
    ISTIO --> MED
```

---

## 2. Boundary Enforcement Matrix

| Service / Gateway | Path / Operation | Allowed Identity Families | Explicitly Blocked (Fail-Closed) | Enforcement Artifact |
| :--- | :--- | :--- | :--- | :--- |
| Kong API Gateway | `/open-banking/v3.1/aisp/accounts` | `tpp-consumers`, `customer-consumers` | `lfi`, `internal-operator`, `agent-fte` | [`kong.yml`](../infrastructure/sandbox/kong/kong.yml) |
| Kong API Gateway | `/souq/tpps` | `tpp-consumers` | `customer`, `lfi`, `internal-operator`, `agent-fte` | [`kong.yml`](../infrastructure/sandbox/kong/kong.yml) |
| Kong API Gateway | `/portal/sandbox` | `tpp-consumers`, `internal-operator-consumers` | `customer`, `lfi`, `agent-fte` | [`kong.yml`](../infrastructure/sandbox/kong/kong.yml) |
| Kong API Gateway | `/internal/sca/consent/authorize` | `customer`, `internal-operator`, `lfi`, `agent-fte` | `tpp-consumers` | [`kong.yml`](../infrastructure/sandbox/kong/kong.yml) |
| Kong API Gateway | `/internal/acl/v4/provider/*` | `lfi`, `internal-operator`, `agent-fte` | `tpp-consumers`, `customer-consumers` | [`kong.yml`](../infrastructure/sandbox/kong/kong.yml) |
| Kong API Gateway | `/api/fte/scrum/approve` | `internal-operator-consumers` only | `agent-fte` (HITL SoD), `tpp`, `lfi`, `customer` | [`kong.yml`](../infrastructure/sandbox/kong/kong.yml) |
| Istio Service Mesh | All 5 workloads in `opf-sandbox` | SPIFFE principals + `request.auth.claims[opf_identity_type]` per path | Cross-boundary & unauthenticated callers | [`05-mtls-mesh-policy.yaml`](../infrastructure/openshift/05-mtls-mesh-policy.yaml) |
| `party-data-service` | `/internal/sca/consent/*/authorize`, `/internal/sca/**`, `/portal/sandbox/**`, `/souq/tpps/**`, `/internal/keycloak/provision`, `/open-banking/v3.1/aisp/accounts` | Route-scoped Spring Security `JwtClaimAuthorizationManager` | Missing JWT (`401`), wrong identity/scope/audience (`403`) | [`ApiSecurityConfig.java`](../identity-access/party-data-service/src/main/java/com/xbank/opf/party/infrastructure/config/security/ApiSecurityConfig.java) |
| `cognitive-layer` | `/open-banking/v3.1/**`, `/souq/tpps/**`, `/ai-intent/**` | `TPP`/`CUSTOMER` (AISP), `TPP` (portal), `AGENT_FTE`/`INTERNAL_OPERATOR` (AI intent) | Expired JWT (`401`), spoofed `X-OPF-Identity-Type`, wrong family/audience (`403`) | [`CognitiveIdentitySeparationFilter.java`](../cognitive-layer/src/main/java/com/xbank/opf/cognitive/adapter/in/web/CognitiveIdentitySeparationFilter.java) |
| `anti-corruption-layer` | `/internal/acl/v4/provider/accounts/**`, `/internal/acl/v4/provider/payments` | `LFI`, `INTERNAL_OPERATOR`, `AGENT_FTE` | `TPP`, `CUSTOMER`, spoofed header, wrong audience (`403`) | [`AclIdentitySeparationFilter.java`](../anti-corruption-layer/src/main/java/com/xbank/opf/acl/infrastructure/adapter/in/web/AclIdentitySeparationFilter.java) |
| `ai-patterns` | `/api/fte/*/execute`, `/api/fte/scrum/start`, `/ws/agent-fte`, `/api/fte/scrum/*/approve` | `INTERNAL_OPERATOR`/`AGENT_FTE` (execution); `INTERNAL_OPERATOR` only (HITL approve) | `AGENT_FTE` self-approval on HITL (`403`), `TPP`, `LFI`, `CUSTOMER` (`403`) | [`FteIdentitySeparationFilter.java`](../ai-patterns/src/main/java/com/xbank/opf/patterns/fte/web/FteIdentitySeparationFilter.java) |
| `mediator-layer` | `PAYMENT_COMMAND`, `CUSTOMER_SCA_EVENT`, `TPP_ADMISSION_EVENT`, `HITL_OVERRIDE` | Pure-domain `MediatorIdentityPolicy` per intent family | Cross-boundary callers (`UnauthorizedMediatorIdentityException`) | [`MediatorIdentityPolicy.java`](../mediator-layer/src/main/java/com/xbank/opf/mediator/domain/model/MediatorIdentityPolicy.java) |

---

## 3. Anti-Spoofing & HITL Separation-of-Duties Invariants

1. **Header vs. JWT Consistency**: Whenever both `Authorization: Bearer|DPoP <jwt>` and `X-OPF-Identity-Type` are supplied, runtime filters verify exact equality and fail closed (`403`) on mismatch (`IDENTITY_SPOOFING_DETECTED`).
2. **External Isolation from Core BaaS ACL**: `TPP` and `CUSTOMER` identities are blocked at Kong, Istio, and `AclIdentitySeparationFilter` from invoking `/internal/acl/v4/**`.
3. **HITL Separation of Duties**: `AGENT_FTE` identities can execute bounded Agent-FTE tasks (`/api/fte/{role}/execute`), but are strictly forbidden from approving HITL Scrum/governance gates (`/api/fte/scrum/{workflowId}/approve` and `HITL_OVERRIDE`), which require `INTERNAL_OPERATOR`.
4. **Executable CI Verification**: `CaapFapi2ExecutableComplianceCiTest.caapInfraGate04_verifiesCrossGatewayAndMeshIdentitySeparationPolicies` plus per-module filter/policy test suites verify every rule on every PR.
