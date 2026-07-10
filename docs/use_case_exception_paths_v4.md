# OPF Use-Case Exception Paths V4

This document defines the technical and business exception paths for OPF_Agentive_Platform_V4 use cases. It supports HLD, LLD, CAB, ARB, test planning, and the CEC/HLD presentation exception chapter.

The exception model follows the paired AI-native bibles: [AI-Native Architecture Pillars Bible](ai-native-pillars.md) and [AI-Native MCP Agent Communication Bible](ai-native.md). It also aligns with the BaaS provider integration design, semantic cache gate, probabilistic-to-deterministic sandwich model, W3C traceability, and Agent-FTE RACI.

![OPF Use-Case Exception Paths](diagrams/rendered/OPF_Use_Case_Exception_Paths_v4.svg)

## Exception Operating Model

Every exception follows the same bank-grade branch:

1. Detect the exception through gateway, use-case, ACL, mediator, harness, or telemetry control.
2. Classify it as technical, business, security, compliance, or HITL-required.
3. Contain side effects by failing closed, freezing writes, or stopping retries.
4. Recover through deterministic fallback, bounded retry, source refresh, saga reconciliation, compensation, or HITL remediation.
5. Record W3C trace context, epoch fields, owner, policy result, user-safe response, and recovery state.
6. Learn through test hardening, runbook update, skill promotion, or backlog item after approval.

An exception is not considered handled until the response, evidence, owner, retry or approval state, and testable recovery rule are recorded.

## Use-Case Exception Catalogue

| Domain | Use Case | Most Probable Technical Exception | Most Probable Business Exception | Deterministic Handling Path | Primary Owners |
|---|---|---|---|---|---|
| TPP and consent | TPP application | IdP provisioning adapter unavailable. | High-risk evidence or reviewer conflict. | Keep application `PENDING_REVIEW`, open Jira HITL gate, preserve audit package, block client issuance. | Agent4, Agent3 |
| TPP and consent | Consent lifecycle | JWT, mTLS, DPoP, or SCA callback proof fails. | Consent revoked, expired, or scope not authorized. | Fail closed, return standards-aligned error, record deny decision with trace and epoch. | Identity service, Agent3 |
| AISP resources | Account list | BaaS account API timeout or mapping error. | Customer account not entitled for consented TPP. | Use circuit breaker and optional fresh silver copy; otherwise return audited `503` or `403`. | Agent6, Agent9 |
| AISP resources | Balance read | Silver-copy freshness SLA breached. | Balance scope missing or minimized field forbidden. | Bypass stale projection to source or return stale-data-safe response per policy. | Agent8, Agent9 |
| AISP resources | Transactions read | Pagination, date filter, or provider schema drift. | Consent purpose does not allow transaction history. | Reject invalid filter, quarantine adapter drift, deny unsupported purpose. | Agent6, Agent8 |
| Loan resources | Loan list | Loan adapter returns incompatible provider contract. | Loan hidden by entitlement or product status. | Map to OPF error, quarantine contract drift, deny non-entitled resource. | Agent6, Agent8 |
| Loan resources | Loan schedule and payoff quote | Quote or schedule freshness expired. | Customer requests quote outside valid product rules. | Re-fetch authoritative source, time-box quote, return validity and denial reason. | Agent8, Agent10 |
| Loan resources | Credit offers | Risk API unavailable or slow. | Eligibility or risk policy declines offer. | Degrade to no-offer response with reason code and evidence; no model override. | Agent3, Agent10 |
| Payments | Payment consent | Idempotency store, signature, or consent-state conflict. | Debtor, creditor, amount, currency, or purpose mismatch. | Reject before side effect, preserve idempotency key, route to HITL if disputed. | Agent6, Agent3 |
| Payments | Payment submit and status | Timeout after accepted command creates uncertainty. | Insufficient funds, sanctions/risk block, or business cutoff. | Use transactional outbox, saga, status projection, reconciliation, compensation, and DLQ. | Agent7, Agent9 |
| Agentive SDLC | PRD/BRD to architecture package | DLP, budget, semantic cache, model route, schema, confidence, or memory trust fails. | CAB/HITL rejection or PRD scope conflict. | Stop side effect, deterministic fallback, Jira approval gate, memory freeze if needed. | Agent5, Agent4 |

## Domain Playbooks

### TPP And Consent

**Technical exception:** proof or SCA callback failure.

**Business exception:** high-risk TPP, incomplete evidence, revoked consent, expired consent, or insufficient scope.

**Handling path:** fail closed, return `401`, `403`, or `409` with correlation data, open HITL where remediation is possible, record proof status and consent state, then remediate through re-authentication, re-submission, or denial.

**Required tests:** expired token, wrong issuer, wrong audience, missing scope, invalid identity type, DPoP proof mismatch, mTLS client mismatch, revoked consent, expired consent, and high-risk TPP review.

### AISP Resource Reads

**Technical exception:** BaaS provider timeout, schema drift, or stale silver-copy projection.

**Business exception:** consent scope, resource ownership, or purpose mismatch.

**Handling path:** validate consent and entitlement, apply bounded retry and circuit breaker, check silver-copy freshness and lineage, return fresh data, audited `403`, audited `503`, or stale-safe status per policy.

**Required tests:** provider timeout, mapper failure, stale source timestamp, forbidden field, wrong resource ID, unsupported transaction purpose, and invalid pagination or date filter.

### Loan Resources

**Technical exception:** payoff quote, schedule, or credit offer freshness failure.

**Business exception:** entitlement, product status, or eligibility decline.

**Handling path:** revalidate consent and entitlement, refresh authoritative source, time-box quote validity, map denial reason, and block any model override of risk or product policy.

**Required tests:** expired payoff quote, missing schedule, incompatible loan payload, entitlement denial, restricted product state, risk API timeout, and credit offer decline.

### Payments

**Technical exception:** timeout after payment command acceptance.

**Business exception:** consent mismatch, insufficient funds, sanctions/risk block, or business cutoff decline.

**Handling path:** persist idempotency key and command state, write outbox event in the same transaction, execute once through saga worker, reconcile provider status, compensate or manually repair if needed, publish user-safe status, and record evidence.

**Required tests:** duplicate submit, idempotency replay, provider timeout after acceptance, retry budget exhausted, DLQ path, reconciliation mismatch, compensation path, insufficient funds, sanction block, amount mismatch, and cutoff denial.

### Agentive SDLC

**Technical exception:** prompt injection, context poisoning, DLP failure, stale semantic-cache candidate, budget exhaustion, schema mismatch, low confidence, or untrusted memory.

**Business exception:** Front Deployed Engineer, CAB/ARB, product, risk, or compliance rejection.

**Handling path:** run AI Security and DLP gates, route down to deterministic rule, semantic cache, small model, alternate model, or HITL, apply sandwich exit, freeze memory or deployment writes where needed, and promote new skills only after Jira approval.

**Required tests:** prompt injection corpus, PII leakage, cache write rejection for fallback/HITL outputs, budget exhaustion, low-confidence model response, schema mismatch, untrusted memory, HITL rejection, and CAB rejection.

## Design Principles

- Authorization, consent, proofing, DLP, and side-effect decisions fail closed.
- Business denials must use reason codes and evidence without exposing sensitive policy internals.
- Technical uncertainty must not masquerade as business success.
- Payment ambiguity after accepted command is handled through outbox, saga, idempotency, reconciliation, compensation, and DLQ, not blind retry.
- Silver copies are read optimizations only and must carry source timestamp, lineage, consent visibility, minimization metadata, and freshness SLA.
- Model output cannot trigger provider calls, deployment, memory promotion, or CAB/ARB evidence acceptance until the deterministic sandwich exit passes.
- Fallback and HITL-required AI outputs must not be written to semantic cache.
- Every exception must carry W3C trace context and epoch fields for audit and replay.

## Evidence Requirements

Each exception evidence record should include:

| Field | Purpose |
|---|---|
| `traceparent` and `tracestate` | Cross-service and cross-tool correlation. |
| `epochSeconds`, `epochMillis`, `occurredAt` | Audit ordering and replay evidence. |
| `domain` and `useCase` | OPF ownership and test mapping. |
| `exceptionClass` | Technical, business, security, compliance, or HITL-required. |
| `decision` | Accepted, denied, degraded, retried, compensated, or HITL-required. |
| `ownerAgent` and `humanOwner` | Agent-FTE and accountable human owner. |
| `policyResult` | Consent, scope, DLP, FAPI proof, business rule, or AI Security result. |
| `userSafeResponse` | External response without sensitive internal details. |
| `recoveryState` | Retry, replay, reconciliation, compensation, manual repair, or closed. |
| `testEvidence` | Negative test, contract test, runbook, or CAB/ARB evidence link. |

## Backlog Implications

1. Add negative tests for every catalogue row before promoting the relevant domain slice.
2. Add a shared exception taxonomy to HLD, LLD, API error models, logs, and evidence events.
3. Persist exception evidence with W3C trace and epoch fields.
4. Add OpenTelemetry metrics for deny count, provider timeout, stale projection, idempotency conflict, DLQ count, HITL exception, semantic-cache stale/write-rejected, and sandwich fallback.
5. Add runbooks for TPP proof failure, consent revocation dispute, stale silver copy, provider outage, payment ambiguity, and AI memory freeze.
