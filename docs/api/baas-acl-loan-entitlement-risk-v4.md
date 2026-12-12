# OPF-15 (OPF4-T10): Hexagonal BaaS ACL Slices for Loan, Entitlement & Risk APIs

## Added Slices (`/internal/acl/v4/provider/**`)
- **Loan Query Slice (`GET /internal/acl/v4/provider/loans/{loanId}`):**
  - Domain: `ProviderLoan`, `AclSliceStatus`, `BaaSProviderLoanPort`
  - Application & Adapters: `QueryProviderLoanUseCase`, `ProviderLoanService`, `BaaSProviderLoanAdapter`, `ProviderLoanAclController`
- **Entitlement Query Slice (`GET /internal/acl/v4/provider/entitlements/{subjectId}`):**
  - Domain: `ProviderEntitlement`, `BaaSProviderEntitlementPort`
  - Application & Adapters: `QueryProviderEntitlementUseCase`, `ProviderEntitlementService`, `BaaSProviderEntitlementAdapter`, `ProviderEntitlementAclController`
- **Risk Evaluation Slice (`POST /internal/acl/v4/provider/risk/evaluate`):**
  - Domain: `ProviderRiskAssessment`, `BaaSProviderRiskPort`
  - Application & Adapters: `EvaluateProviderRiskUseCase`, `ProviderRiskService`, `BaaSProviderRiskAdapter`, `ProviderRiskAclController`

All three slices preserve hexagonal domain boundaries (zero framework imports in `domain/**`), record `AclEvidenceEvent` outcomes via `AclAuditPort`, and map domain outcomes deterministically (`200 OK`, `403 FORBIDDEN`, `503 SERVICE_UNAVAILABLE`).
