# BaaS Provider Integration Low-Level Design V4

## Purpose

This LLD turns the BaaS Provider system design into implementation-ready boundaries for OPF controllers, IDAP/identity-access consent enforcement, mediator orchestration, and ACL adapters. It follows hexagonal architecture: inbound adapters call primary ports, application services enforce use-case policy, and outbound adapters translate to BaaS provider.

The LLD is constrained by [AI-Native Architecture Pillars Bible](ai-native-pillars.md) and [AI-Native MCP Agent Communication Bible](ai-native.md). Agent-generated designs, MCP tool calls, memory writes, and integration actions must flow through the model-agnostic harness, consent checks, mediator/outbox, ACL ports, and HITL gates.

![AI-Native Bible Governance](diagrams/rendered/AI_Native_Bible_Governance_v4.svg)

![ACL Provider C4 Component](diagrams/rendered/OPF_ACL_Provider_C4_Component_v4.svg)

![OPF ACL Tactical DDD Model](diagrams/rendered/OPF_ACL_DDD_Tactical_Model_v4.svg)

## Package And Module Layout

Target package layout by module:

```text
cognitive-layer
+-- adapter/in/web
+-- application/service
+-- domain/model/openfinance
+-- domain/port/in
+-- domain/port/out
+-- infrastructure/adapter/out/identity
+-- infrastructure/adapter/out/mediator

identity-access/party-data-service
+-- infrastructure/adapter/in/web
+-- application/port/in
+-- application/port/out
+-- application/service
+-- domain/model
+-- infrastructure/adapter/out/persistence
+-- infrastructure/adapter/out/idp

mediator-layer
+-- application/service
+-- domain/model/payment
+-- domain/port/in
+-- domain/port/out
+-- infrastructure/adapter/in/kafka
+-- infrastructure/adapter/out/outbox
+-- infrastructure/adapter/out/acl

anti-corruption-layer
+-- application/port/in
+-- application/service
+-- domain/model
+-- domain/port/out
+-- infrastructure/adapter/in/web
+-- infrastructure/adapter/out
+-- infrastructure/config
```

New source names should use `BaaSProvider*` types for provider-facing ports, adapters, DTOs, tests, and documentation. The implemented account-query slice keeps OPF application names in `ProviderAccount*` records and keeps BaaS provider behavior behind `BaaSProviderAccountPort`.

## Primary Ports

| Port | Module | Method Shape | Responsibility |
|---|---|---|---|
| `GetAccountsUseCase` | cognitive-layer | `OpenFinanceAccountsResponse getAccounts(ResourceAccessCommand command)` | Consent-bound account listing. |
| `GetBalancesUseCase` | cognitive-layer | `OpenFinanceBalancesResponse getBalances(AccountResourceQuery query)` | Balance read with permission and minimization. |
| `GetTransactionsUseCase` | cognitive-layer | `OpenFinanceTransactionsResponse getTransactions(TransactionResourceQuery query)` | Transaction read with date and pagination rules. |
| `GetLoansUseCase` | cognitive-layer | `OpenFinanceLoansResponse getLoans(ResourceAccessCommand command)` | Loan account listing. |
| `GetLoanScheduleUseCase` | cognitive-layer | `OpenFinanceScheduleResponse getSchedule(LoanResourceQuery query)` | Repayment schedule exposure. |
| `GetPayoffQuoteUseCase` | cognitive-layer | `OpenFinancePayoffQuoteResponse getPayoffQuote(LoanResourceQuery query)` | Time-bound payoff quote. |
| `CreatePaymentConsentUseCase` | mediator-layer or identity-access | `PaymentConsentResponse createPaymentConsent(CreatePaymentConsentCommand command)` | Payment consent lifecycle and evidence. |
| `SubmitPaymentUseCase` | mediator-layer | `PaymentSubmissionResponse submitPayment(SubmitPaymentCommand command)` | Idempotent payment submission through BaaS provider. |
| `GetPaymentStatusUseCase` | mediator-layer | `PaymentStatusResponse getStatus(PaymentStatusQuery query)` | Payment status from projection and BaaS provider reconciliation. |
| `QueryProviderAccountUseCase` | anti-corruption-layer | `ProviderAccountQueryResult queryAccount(ProviderAccountQueryCommand command)` | Implemented internal ACL use case for BaaS provider account query with trace, epoch, evidence, business deny, technical fallback, and unavailable outcomes. |

## Secondary Ports

| Port | Implemented By | Purpose |
|---|---|---|
| `ConsentDecisionPort` | identity-access adapter | Validate active consent, scope, resource binding, expiry, revocation, TPP/client binding. |
| `CustomerEntitlementPort` | ACL or BaaS provider customer adapter | Validate customer ownership, delegated party rights, KYC/eligibility where needed. |
| `BaaSProviderAccountPort` | BaaS provider account ACL adapter | Retrieve accounts, balances, transactions, beneficiaries, statements. |
| `SilverCopyAccountPort` | silver-copy projection adapter | Return a freshness-checked fallback account projection for technical provider failures only. |
| `BaaSProviderLoanPort` | BaaS provider loan ACL adapter | Retrieve loans, schedules, arrears, payoff quote, credit offers. |
| `BaaSProviderPaymentPort` | BaaS provider payment ACL adapter | Submit payment, get status, reconcile rail/core references. |
| `BaaSProviderRiskPort` | BaaS provider risk ACL adapter | Assess payment, credit-offer, suspicious API patterns. |
| `AuditPort` | Kafka/audit adapter | Write permit/deny and operation evidence. |
| `OutboxPort` | mediator persistence adapter | Persist commands/events atomically before side effects. |

## Request Context Object

Every OPF use case should receive a structured context rather than raw headers:

```java
record OpenFinanceRequestContext(
        String interactionId,
        String correlationId,
        String tppId,
        String clientId,
        String customerId,
        String consentId,
        Set<String> scopes,
        String certificateFingerprint,
        String dpopThumbprint,
        Instant requestTime
) {}
```

The controller builds this from Spring Security authentication, headers, and gateway-normalized claims. The application layer uses it for consent, entitlement, audit, and ACL calls.

## Resource Read Algorithm

1. Controller validates route shape, FAPI headers, and request parameters.
2. Controller maps headers and security claims to `OpenFinanceRequestContext`.
3. Use case calls `ConsentDecisionPort`.
4. Use case calls `CustomerEntitlementPort`.
5. Use case calls the relevant BaaS provider ACL port.
6. ACL adapter maps BaaS provider IDs and payloads to OPF domain DTOs.
7. Response mapper applies data minimization based on consent scopes.
8. Use case writes `AccountDataAccessed` or `LoanDataAccessed` audit event.
9. Controller returns `Data`, `Links`, and `Meta` envelope.

## Payment Submit Algorithm

1. Controller validates idempotency key, request signature target, FAPI headers, and request body.
2. Use case validates payment consent and exact match of amount, currency, debtor, creditor, reference, and execution date.
3. Use case computes request hash and checks idempotency record.
4. Use case calls `BaaSProviderRiskPort` for fraud/risk decision.
5. Use case persists `PaymentCommandAccepted` and outbox event in the same transaction.
6. Worker reads outbox event and invokes `BaaSProviderPaymentPort.submitPayment`.
7. ACL adapter translates OPF payment instruction to BaaS provider payment command.
8. Worker persists BaaS provider reference and status projection.
9. Audit adapter emits payment lifecycle event.
10. Status endpoint returns local projection, with BaaS provider reconciliation when required.

## ACL Adapter Contracts

### Account Adapter

Implemented account-query slice:

```java
interface BaaSProviderAccountPort {
    ProviderAccount fetchAccount(ProviderAccountQueryCommand command);
}

interface SilverCopyAccountPort {
    Optional<ProviderAccount> findFreshAccount(String accountId, Instant notOlderThan);
}

interface AclAuditPort {
    void record(AclEvidenceEvent event);
}
```

Target expanded account adapter:

```java
interface BaaSProviderAccountPort {
    List<BaaSProviderAccountSnapshot> getAccounts(BaaSProviderCustomerReference customerReference);
    BaaSProviderBalanceSnapshot getBalances(BaaSProviderAccountReference accountReference);
    BaaSProviderTransactionPage getTransactions(BaaSProviderTransactionQuery query);
}
```

Mapping rules:

| BaaS provider Field | OPF Field | Rule |
|---|---|---|
| BaaS provider account primary key | `AccountId` | Replace with stable provider resource ID. |
| IBAN/account number | `Account.Identification` | Mask or omit unless consent permits. |
| Current/available ledger fields | `Balance` | Map to standards-aligned type and currency. |
| Internal transaction code | `Transaction.Code` or proprietary extension | Expose only approved taxonomy. |

### Loan Adapter

```java
interface BaaSProviderLoanPort {
    List<BaaSProviderLoanSnapshot> getLoans(BaaSProviderCustomerReference customerReference);
    BaaSProviderRepaymentSchedule getRepaymentSchedule(BaaSProviderLoanReference loanReference);
    BaaSProviderPayoffQuote getPayoffQuote(BaaSProviderLoanReference loanReference);
    List<BaaSProviderCreditOffer> getCreditOffers(BaaSProviderCustomerReference customerReference);
}
```

Mapping rules:

| BaaS provider Field | OPF Field | Rule |
|---|---|---|
| BaaS provider loan ID | `LoanId` | Tokenize as provider resource ID. |
| Installment schedule | `RepaymentSchedule` | Expose due date, amount, status, and allocation only when consented. |
| Arrears/restructure state | Loan status extension | Expose safe OpenFinance status or bank-specific extension. |
| Payoff amount | `PayoffQuote` | Include quote expiry and generation timestamp. |

### Payment Adapter

```java
interface BaaSProviderPaymentPort {
    BaaSProviderPaymentSubmissionResult submitPayment(BaaSProviderPaymentInstruction instruction);
    BaaSProviderPaymentStatus getPaymentStatus(BaaSProviderPaymentReference paymentReference);
}
```

Mapping rules:

| OPF Command | BaaS provider Command | Rule |
|---|---|---|
| Payment consent ID | BaaS provider payment memo/reference | Keep OPF consent ID for traceability, not as BaaS provider authority. |
| Idempotency key | BaaS provider duplicate-prevention key or OPF outbox key | Use OPF idempotency as source of replay truth. |
| Debtor/creditor details | BaaS provider payment instruction | Validate exact match before mapping. |
| BaaS provider status | OPF status | Normalize to accepted, rejected, pending, settled, failed. |

## Error Mapping

| Condition | OPF Status | Provider Code |
|---|---|---|
| Missing/invalid token | 401 | `OPF_AUTH_INVALID_TOKEN` |
| TPP inactive or role mismatch | 403 | `OPF_TPP_NOT_ALLOWED` |
| Consent inactive, expired, revoked, or missing scope | 403 | `OPF_CONSENT_DENIED` |
| Resource not owned or not visible under consent | 404 | `OPF_RESOURCE_NOT_VISIBLE` |
| Idempotency key replay mismatch | 409 | `OPF_IDEMPOTENCY_CONFLICT` |
| Payment does not match consent | 422 | `OPF_PAYMENT_CONSENT_MISMATCH` |
| BaaS provider timeout or circuit breaker open | 503 | `OPF_BAAS_PROVIDER_UNAVAILABLE` |
| BaaS provider downstream failure | 502 | `OPF_BAAS_PROVIDER_DOWNSTREAM_FAILURE` |

Every error response includes `x-fapi-interaction-id`, `correlationId`, provider error code, safe message, and audit pointer.

The implemented ACL slice separates exception behavior:

| Exception Class | Result | Fallback Rule |
|---|---|---|
| `BaaSProviderBusinessException` | `BUSINESS_REJECTED` | No silver-copy fallback; business denies are deterministic fail-closed outcomes. |
| `BaaSProviderTechnicalException` with fresh projection | `TECHNICAL_FALLBACK` | Use `SilverCopyAccountPort` only when `sourceTimestamp >= now - opf.acl.resilience.silver-copy-max-age`. |
| `BaaSProviderTechnicalException` without fresh projection | `TECHNICAL_UNAVAILABLE` | Return unavailable and record evidence; do not synthesize provider facts. |

## Sequence Diagrams

- Resource access: ![BaaS Provider Resource Access Sequence](diagrams/rendered/BaaS_Provider_Resource_Access_Sequence_v4.svg)
- Payment and loan integration: ![BaaS Provider Payment Loan Sequence](diagrams/rendered/BaaS_Provider_Payment_Loan_Sequence_v4.svg)

## Testing Gates

| Test Type | Required Examples |
|---|---|
| Domain | Consent scope checks, payment consent exact match, provider resource ID rules, payoff quote validity. |
| Application | Use case calls consent before ACL, denies before BaaS provider call, emits audit for permit/deny. |
| ACL adapter | BaaS provider account, loan, payment payload mapping and error translation. |
| Contract | OpenAPI response shape, field minimization, BaaS provider sandbox stubs. |
| Security | JWT gates, DPoP proof, FAPI headers, idempotency replay rejection. |
| Resilience | BaaS provider timeout, circuit breaker open, outbox retry, Kafka DLQ, duplicate payment submit. |

Current executable evidence:

| Module | Gate | Measured Instruction Coverage |
|---|---|---|
| `cognitive-layer` | JaCoCo 0.8.15, 86% minimum | 96.69% |
| `anti-corruption-layer` | JaCoCo 0.8.15, 86% minimum | 87.40% |
| `opf-nebras-java-sdk` | JaCoCo 0.8.15, 86% minimum | 95.45% |

## Implementation Backlog

1. Add `OpenFinanceRequestContext` and controller mappers.
2. Add `ConsentDecisionPort` adapter to identity-access validation endpoint or direct service boundary.
3. Expand cognitive-layer primary ports for balances, transactions, loans, schedules, payoff quotes, and credit offers.
4. Expand mediator primary ports for payment consent, submit, and status.
5. Retire `CoreBankingPort` after downstream callers migrate to typed BaaS provider account, loan, payment, entitlement, risk, and audit ports.
6. Add local BaaS provider stub adapters and contract tests before live BaaS provider clients.
7. Add OpenAPI contract validation and ArchUnit gates to CI.
