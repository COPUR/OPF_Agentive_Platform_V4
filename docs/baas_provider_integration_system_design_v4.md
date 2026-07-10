# BaaS Provider Integration System Design V4

## Scope

This document defines how OPF_Agentive_Platform_V4 integrates with the BaaS provider as the bank-side Open Finance provider and core banking/loan system. It is based on the BaaS provider solution, HLD, and detailed-design inputs supplied for this architecture baseline.

The design keeps OPF as the regulated Open Finance API, consent, agentive orchestration, and governance layer. The BaaS provider remains the provider system of record for customer, account, loan, payment, risk, and compliance capabilities. All BaaS provider integration is isolated behind anti-corruption ports and adapters.

The integration is governed by the paired AI-native bibles: [AI-Native Architecture Pillars Bible](ai-native-pillars.md) for strategic AI-native constraints and [AI-Native MCP Agent Communication Bible](ai-native.md) for runtime agent, MCP, memory, HITL, traceability, epoch, and kill-switch controls.

## Current Implementation Answer

| Question | Current State | Target From This Design |
|---|---|---|
| Business use cases implemented? | Partially. `identity-access` implements consent lifecycle, TPP admission/provisioning, and JWT claim gates. `cognitive-layer` has an account-fetch use-case boundary. `anti-corruption-layer` now implements the first typed BaaS provider account query slice with deterministic business/technical exception outcomes. Balance, transaction, loan, payment, and credit-offer use cases remain backlog. | Implement the remaining account, balance, transaction, loan, schedule, payoff quote, credit offer, payment consent, payment submit, and payment status use cases through OPF input ports and BaaS provider ACL output ports. |
| Anti-corruption layer HLD/detail design? | Improved. `anti-corruption-layer` now has `ProviderAccountAclController`, `QueryProviderAccountUseCase`, `ProviderAccountQueryService`, `BaaSProviderAccountPort`, `SilverCopyAccountPort`, `AclAuditPort`, typed domain records, exception taxonomy, and 12-factor `AclResilienceProperties`. `CoreBankingPort` remains only as a compatibility seam. | Extend the same pattern to loan, payment, customer-entitlement, risk, and audit adapters with OpenFinance-facing domain models and BaaS provider-facing DTO/SOAP/REST mappings. |
| CI/CD designs? | Designed and partially executable. Maven reactor passes; JaCoCo 0.8.15 enforces an 86% instruction coverage gate for `cognitive-layer`, `anti-corruption-layer`, and `opf-nebras-java-sdk`. `ai-patterns`, `identity-access`, and `mediator-layer` still need the same gate once their coverage suites are expanded. | Add DevSecOps pipeline gates for Maven/npm/IaC, OpenAPI contract validation, ArchUnit, security scans, container scans, PlantUML render checks, evidence-pack generation, and repo-wide coverage rollout. |

## Integration Principles

- OPF controllers call application use cases, never BaaS provider clients directly.
- OPF use cases enforce consent, TPP trust, scope, customer entitlement, idempotency, and audit before calling ACL ports.
- The BaaS provider adapters translate internal BaaS provider identifiers and payloads into OpenFinance resources without leaking BaaS provider persistence models.
- State-changing calls use mediator/outbox before BaaS provider side effects.
- Resource reads can use synchronous ACL calls or silver-copy read models when latency or resilience requires it.
- Every permit and deny decision records `traceId`, `interactionId`, `correlationId`, `tppId`, `clientId`, `consentId`, resource type, and decision.
- AI agents and MCP clients can request integration work only through the model-agnostic harness. They do not bypass OPF use cases, consent decisions, mediator/outbox, ACL ports, or HITL approval.

## Level 1: System Context

![BaaS Provider C4 Context](diagrams/rendered/BaaS_Provider_C4_Context_v4.svg)

At context level, OPF is the Open Finance provider facade. The BaaS provider is the internal provider system of record. TPPs do not call the BaaS provider directly. Customers authorize consent through IAM/IDAP, while OPF controllers expose Open Finance APIs and route approved resource or command access through ACL ports.

| Actor/System | Responsibility |
|---|---|
| TPP application | Calls regulated Open Finance APIs with mTLS, OAuth/FAPI claims, DPoP or certificate-bound proof, and required FAPI headers. |
| Customer | Authenticates, approves, renews, and revokes consent through IAM/IDAP journeys. |
| OPF_Agentive_Platform_V4 | Hosts Open Finance controllers, consent/TPP admission, agent governance, mediator, ACL, audit, and evidence generation. |
| BaaS provider | Owns customer, account, loan, payment, credit, risk, and compliance data and workflows. |
| Regulator/audit | Consumes evidence packs, audit trails, and compliance reports. |

## Level 2: Container Integration

![BaaS Provider C4 Container](diagrams/rendered/BaaS_Provider_C4_Container_v4.svg)

| Container | Integration Role |
|---|---|
| Kong API/AI Gateway | Enforces API family routing, mTLS, request limits, FAPI headers, DPoP policy target, and correlation propagation. |
| Identity Access / IDAP | Owns consent lifecycle, TPP admission, JWT claim gates, IdP client provisioning, and future consent decision API. |
| Cognitive Layer | Hosts OPF resource controllers and durable workflow ports. It should be split into account, loan, payment, and customer use cases as implementation matures. |
| Mediator Layer | Owns command acceptance, transactional outbox, idempotency, state transitions, and async event publication for payment and write use cases. |
| Anti-Corruption Layer | Owns all BaaS provider integration. It maps OpenFinance domain requests to BaaS provider account, loan, payment, customer, and risk APIs. |
| AI Patterns | Agent6-Agent10 can generate HLD/LLD, data requirements, SRE sizing, DevSecOps gates, and evidence, but must not bypass use-case or ACL controls. |
| BaaS provider APIs | Internal BaaS provider APIs or adapters for account, loan, payment, customer entitlement, risk, and audit. |

## Level 3: Component Integration

![BaaS Provider C4 Component](diagrams/rendered/BaaS_Provider_C4_Component_v4.svg)

![OPF ACL Tactical DDD Model](diagrams/rendered/OPF_ACL_DDD_Tactical_Model_v4.svg)

The OPF component model follows hexagonal boundaries:

| Layer | Components |
|---|---|
| Inbound adapters | `OpenFinanceController`, `ConsentController`, `TppProvisioningController`, future `LoanResourceController`, future `PaymentInitiationController`. |
| Primary ports | `GetAccountsUseCase`, `GetBalancesUseCase`, `GetTransactionsUseCase`, `GetLoansUseCase`, `GetLoanScheduleUseCase`, `CreatePaymentConsentUseCase`, `SubmitPaymentUseCase`, `GetPaymentStatusUseCase`. |
| Application services | Consent-enforcing account, loan, and payment services with audit and idempotency orchestration. |
| Secondary ports | `ConsentDecisionPort`, `CustomerEntitlementPort`, BaaS provider account/loan/payment/risk ports, `AuditPort`, `OutboxPort`. |
| Outbound adapters | BaaS provider account, loan, payment, customer-entitlement, and risk ACL adapters, `KafkaAuditAdapter`, `OutboxRepositoryAdapter`. |

New ACL work should use `BaaSProvider*` names for ports, adapters, DTOs, tests, and documentation so code and architecture language stay aligned.

The first implemented ACL slice now proves the target pattern for account lookup. `ProviderAccountAclController` maps FAPI headers, consent ID, TPP ID, `traceparent`, and `x-opf-epoch` into `ProviderAccountQueryCommand`; `ProviderAccountQueryService` calls `BaaSProviderAccountPort`, falls back to `SilverCopyAccountPort` only for technical failures and fresh projections, records `AclEvidenceEvent` through `AclAuditPort`, and returns typed outcomes rather than ambiguous provider strings.

## Business Use Case Map

Technical and business exception behavior for these use cases is governed by [OPF Use-Case Exception Paths](use_case_exception_paths_v4.md). The exception catalogue must be tested with negative paths before each domain slice is promoted beyond sandbox.

| OPF Use Case | Controller | Required Checks | BaaS provider ACL port | Response |
|---|---|---|---|---|
| Account list | `GET /open-banking/v3.1/aisp/accounts` | TPP active, JWT scope, active consent, resource ownership | `BaaSProviderAccountPort.getAccounts` | OpenFinance `Data.Account`, `Links`, `Meta` |
| Balance read | `GET /open-banking/v3.1/aisp/accounts/{id}/balances` | `ReadBalances`, entitlement, data minimization | `BaaSProviderAccountPort.getBalances` | OpenFinance balance resource |
| Transactions read | `GET /open-banking/v3.1/aisp/accounts/{id}/transactions` | `ReadTransactions*`, date filters, pagination | `BaaSProviderAccountPort.getTransactions` | OpenFinance transaction resource |
| Loan list | `GET /openfinance/v1/loans` or versioned OPF equivalent | loan consent, customer entitlement | `BaaSProviderLoanPort.getLoans` | Consented loan summaries |
| Loan schedule | `GET /openfinance/v1/loans/{id}/schedule` | schedule permission, minimized fields | `BaaSProviderLoanPort.getRepaymentSchedule` | Repayment schedule |
| Payoff quote | `GET /openfinance/v1/loans/{id}/payoff-quote` | payoff permission, quote validity | `BaaSProviderLoanPort.getPayoffQuote` | Time-bound payoff quote |
| Credit offers | `GET /openfinance/v1/credit-offers` | eligibility, policy, consent purpose | `BaaSProviderLoanPort.getCreditOffers` and `BaaSProviderRiskPort.assessCreditOffer` | Eligible offers |
| Payment consent | `POST /openfinance/v1/payment-consents` | request signature, idempotency, customer authorization | consent service and mediator | Payment consent state |
| Payment submit | `POST /openfinance/v1/payments` | consent match, idempotency, risk, available funds | `BaaSProviderPaymentPort.submitPayment` through mediator/outbox | Payment status |
| Payment status | `GET /openfinance/v1/payments/{paymentId}` | TPP/customer visibility | `BaaSProviderPaymentPort.getPaymentStatus` or local projection | Payment status |

## Integration Flows

### Resource Access

![BaaS Provider Resource Access Sequence](diagrams/rendered/BaaS_Provider_Resource_Access_Sequence_v4.svg)

Read flows are synchronous unless an OPF silver copy is used. The use case validates consent and entitlement, calls ACL ports, maps BaaS provider internal data to OpenFinance resources, emits audit events, and returns a standards-aligned envelope.

### Loan And Payment

![BaaS Provider Payment Loan Sequence](diagrams/rendered/BaaS_Provider_Payment_Loan_Sequence_v4.svg)

Loan reads can remain synchronous through ACL. Payment submission should go through mediator/outbox to protect idempotency, retries, compensation, and audit. The BaaS provider is updated by a command adapter; payment status is exposed through local projection plus BaaS provider reconciliation.

## Data And Silver Copy Design

| Data Class | Source Of Record | OPF Store | Synchronization Pattern |
|---|---|---|---|
| Consent and TPP admission | OPF identity-access | MongoDB or PostgreSQL target | Event-carried state transfer with explicit revocation events |
| Account, balance, transaction | BaaS provider | Optional silver-copy projection | CDC plus transactional outbox into CQRS read model |
| Loan, installment, payoff quote | BaaS provider | Optional silver-copy projection | CDC/outbox into CQRS read model with freshness SLA |
| Payment execution | OPF mediator plus BaaS provider | Outbox, payment projection | Saga, idempotent consumer, status projection, reconciliation |
| Audit evidence | OPF audit/evidence store | Immutable object storage and audit indexes | Event sourcing and append-only evidence log |

Silver-copy records must include source timestamp, BaaS provider version or sequence, consent visibility, field minimization metadata, and freshness SLA. Silver copies are not source of record. Synchronization must be replayable, idempotent, and traceable to W3C trace context, epoch, source offset, and approval evidence.

## Security And Compliance Controls

| Control | OPF Responsibility | BaaS provider responsibility |
|---|---|---|
| mTLS and TPP trust | Gateway and mesh enforce client/service identity. | Accept only OPF service identity or private network channel. |
| OAuth/FAPI claims | Identity-access validates issuer, audience, scope, expiry, identity family, and client binding. | Trust OPF-to-BaaS-provider service identity, not TPP token directly. |
| Consent | OPF consent use cases enforce status, scopes, resources, expiry, and revocation. | Provide resource ownership data for entitlement decisions. |
| DPoP/request proof | OPF validates proof before use-case execution. | Not exposed to TPP proof directly. |
| Data minimization | OPF response mappers emit only consented fields. | Return full internal data only to privileged ACL adapters. |
| Audit | OPF writes permit/deny and response metadata. | The BaaS provider returns operation references for traceability. |

## Observability

![OPF Data Memory Lifecycle](diagrams/rendered/OPF_Data_Memory_Lifecycle_v4.svg)

Required trace spans:

1. Gateway to IDAP/OPF controller.
2. OPF controller to consent decision.
3. Use case to customer entitlement.
4. Use case or mediator to ACL.
5. ACL to BaaS provider API.
6. Audit write path.

Metrics must include BaaS provider adapter latency, timeout count, circuit-breaker state, OpenFinance route P95, consent decision count, idempotency conflicts, and audit backlog.

## CI/CD And Release Design

![BaaS Provider CI/CD Pipeline](diagrams/rendered/BaaS_Provider_CICD_Pipeline_v4.svg)

The CI/CD pipeline must gate both OPF implementation and BaaS provider integration contracts:

| Stage | Required Gates |
|---|---|
| Source and metadata | Branch policy, signed commits where required, PR template, ADR/gap reference. |
| Build | Maven test, npm build, TypeScript checks, root aggregator. |
| Architecture | ArchUnit dependency rules, domain framework import ban, hexagonal package rule, ADR link check. |
| Contract | OpenAPI validation, generated docs, provider response-shape tests, BaaS provider ACL contract stubs. |
| Security | SAST, dependency/SCA, secret scan, IaC scan, container scan, DPoP/FAPI negative tests. |
| Integration | Local profile tests, BaaS provider sandbox contract tests, Kafka/outbox tests, Keycloak integration tests. |
| Resilience | Core outage, timeout, retry, DLQ, circuit-breaker, idempotency replay tests. |
| Evidence | CAB/ARB evidence pack, rendered PlantUML, markdown link check, test/scan summary. |
| Deploy | GitOps promotion to sandbox, SIT, UAT, pre-prod, production with approval gates. |

## Delivery Phases

| Phase | Scope | Exit Criteria |
|---|---|---|
| 1. Design baseline | Add BaaS provider integration HLD/LLD and diagrams. | Docs and PlantUML render cleanly. |
| 2. ACL contract slice | Account query slice implemented; extend account, loan, payment, entitlement, risk, and audit ports plus local BaaS provider adapters. | Unit tests prove mapping, business/technical exception behavior, silver-copy fallback, audit evidence, and no controller-to-BaaS-provider direct dependency. |
| 3. Account resource | Implement account/balance/transaction reads through OPF use cases and ACL. | Consent-bound reads return OpenFinance envelopes and audit events. |
| 4. Loan resource | Implement loan list, schedule, payoff, and credit-offer reads. | Internal BaaS provider IDs are hidden; field minimization is tested. |
| 5. Payment initiation | Implement payment consent, submit, status through mediator/outbox and ACL. | Idempotent payment submit survives retries and BaaS provider timeout. |
| 6. Production gates | CI/CD, mTLS, DPoP, OpenTelemetry, evidence packs. | CAB/ARB, security, and compliance gates pass. |
