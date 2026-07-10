# ADR-0008: BaaS Provider ACL Account Query Slice V4

## Status

Accepted

## Date

2026-07-10

## Owners And Approvers

- Owners: Agent6 `OPF_MICROSERVICE_ARCHITECT`, Agent7 `DEVSECOPS_ARCHITECT`, Agent9 `SRE_ARCHITECT`
- HITL approver: Front Deployed Engineer

## Context

The BaaS provider integration design required a real anti-corruption implementation, not only C4 target-state diagrams. The existing ACL module exposed a string-based `CoreBankingPort` compatibility method and console output, which was insufficient for regulated Open Finance behavior, technical/business exception handling, traceability, silver-copy resilience, and TDD evidence.

## Decision

Implement the first BaaS provider account-query slice as a DDD/hexagonal path:

- `ProviderAccountAclController` maps internal ACL route headers into a validated `ProviderAccountQueryCommand`.
- `QueryProviderAccountUseCase` is the primary port.
- `ProviderAccountQueryService` owns application orchestration.
- `BaaSProviderAccountPort`, `SilverCopyAccountPort`, and `AclAuditPort` isolate provider, fallback projection, and evidence boundaries.
- `ProviderAccount`, `AclTraceContext`, `AclEvidenceEvent`, and exception records carry domain language.
- `BaaSProviderBusinessException` becomes deterministic `BUSINESS_REJECTED` with no fallback.
- `BaaSProviderTechnicalException` becomes `TECHNICAL_FALLBACK` only when a fresh silver copy exists; otherwise it becomes `TECHNICAL_UNAVAILABLE`.
- `AclResilienceProperties` externalizes fallback and timeout policy under `opf.acl.resilience.*`.
- JaCoCo 0.8.15 enforces 86% instruction coverage for the implemented ACL module and other coverage-gated Java slices.

## Consequences

- Future loan, payment, entitlement, and risk ACL slices should follow the same shape.
- `CoreBankingPort` remains temporarily for compatibility but should be retired after callers migrate to typed ports.
- Silver-copy fallback is allowed only for technical failures and only inside freshness policy.
- Business denials do not reuse cached or silver-copy data.
- Provider identifiers, payload language, and error details stay behind the ACL boundary.

## Security, Compliance, Resilience, And Data Impacts

- Evidence includes account ID, consent ID, TPP ID, trace ID, FAPI interaction ID, epoch, outcome, reason code, source, and recorded time.
- Structured logs replace console output.
- The design supports mTLS/Vault-backed provider credentials as a target without exposing TPP tokens to the BaaS provider.
- Silver-copy use is deterministic, freshness-scoped, and explicit in the result status.

## Test And CI Evidence

- `ProviderAccountQueryServiceTest`
- `BaaSProviderAdapterTest`
- `InMemorySilverCopyAccountAdapterTest`
- `ProviderAccountAclControllerTest`
- `AclResiliencePropertiesTest`
- `mvn -pl cognitive-layer,anti-corruption-layer,opf-nebras-java-sdk verify`
- `mvn verify`
- Measured instruction coverage: `cognitive-layer` 96.69%, `anti-corruption-layer` 87.40%, `opf-nebras-java-sdk` 95.45%.

## Documentation And Diagram Evidence

- [BaaS Provider Integration System Design](../baas_provider_integration_system_design_v4.md)
- [BaaS Provider Integration LLD](../baas_provider_integration_lld_v4.md)
- [HLD](../hld_document_v4.md)
- [LLD](../lld_document_v4.md)
- [OPF ACL Provider C4 Component](../diagrams/rendered/OPF_ACL_Provider_C4_Component_v4.svg)
- [OPF ACL Tactical DDD Model](../diagrams/rendered/OPF_ACL_DDD_Tactical_Model_v4.svg)
