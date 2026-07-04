# OPF-Agentive-Platform-V3 Gap To-Do List

This backlog turns the role-fit gap analysis into executable work. Items are grouped by the regulated banking capability they unblock.

## P0 - Regulated Security Boundary

- [x] Implement Spring Security resource-server configuration for public and internal APIs.
- [x] Validate OAuth2/OIDC JWT issuer, audience, scopes, expiry, and client binding.
- [ ] Add DPoP proof validation for SDK/API calls.
- [ ] Add mTLS enforcement at Kong and service-mesh boundaries.
- [ ] Model CAAP/FAPI2 required controls as executable tests and pipeline gates.
- [ ] Extend TPP, LFI, customer, internal operator, and Agent-FTE identity separation across all services and gateways.

## P0 - AI Data Protection

- [x] Add first-pass prompt and memory sanitizer for EID, IBAN/account references, emails, phones, and amount fields.
- [x] Sanitize Kafka Open Finance event payloads before agent dispatch.
- [x] Sanitize user prompts, retrieved memory history, and model responses before persistence.
- [ ] Replace regex-only sanitization with structured JSON field classification for Open Finance payloads.
- [ ] Add irreversible token mapping and deterministic reconstruction for approved downstream execution.
- [ ] Add prompt-injection, context-poisoning, and raw-PII regression corpus.

## P0 - Consent And TPP Admission

- [x] Replace mock SCA status with consent state machine persistence.
- [x] Add consent expiry, revocation, re-authentication, and scope validation.
- [ ] Replace in-memory consent repository with MongoDB-backed consent persistence and indexes.
- [x] Replace mock Keycloak credentials with real IdP client provisioning adapter.
- [x] Add TPP admission risk states, reviewer decisions, evidence capture, and audit trails.
- [ ] Add Keycloak Admin API integration test and secret-source binding for `opf.idp.provider=keycloak`.
- [x] Publish OpenAPI contracts for `/souq/tpps/*`, `/internal/sca/*`, and Open Finance resource APIs.
- [ ] Add OpenAPI contract validation and generated API docs to CI.

## P1 - API Platform And Kong

- [ ] Split Kong routes by Open Finance API family, partner portal, developer portal, and AI ingress.
- [ ] Add TPP-level quotas, rate limits, spike arrest, and replay protections.
- [ ] Add Kong audit logging with correlation IDs and consent IDs.
- [ ] Add developer portal API catalogue metadata and onboarding workflow states.
- [ ] Define error models and standards-aligned response envelopes.

## P1 - Platform Resilience

- [ ] Implement mediator transactional outbox persistence and publisher.
- [ ] Add Kafka retry, DLQ, poison-message handling, and idempotency keys.
- [ ] Add Temporal retry policies, compensation paths, and long-running workflow observability.
- [ ] Define DR/BCP runbooks for Kafka, Temporal, MongoDB, Postgres, and gateway failure modes.
- [ ] Add pod disruption budgets, HPA, resource requests/limits, and network policies.

## P1 - Observability And Evidence

- [ ] Add OpenTelemetry tracing across gateway, cognitive, mediator, identity, and ACL services.
- [ ] Define SLO/SLI documents for availability, latency, consent completion, admission turnaround, and AI safety gates.
- [ ] Add structured audit events for security decisions, consent decisions, agent actions, and admin overrides.
- [ ] Generate CAB/ARB evidence packs from CI test, scan, and deployment outputs.
- [ ] Add log redaction tests and runtime log-sanitizer enforcement.

## P2 - Governance And Delivery System

- [x] Add TDD and documentation evidence guardrail with PR checklist and CI verifier.
- [x] Refactor PUML/C4 diagrams, render SVGs, and verify markdown diagram references.
- [x] Expand Agent-FTE workforce catalogue to Agents 1-10 with OPF microservice, DevSecOps, data, SRE, and business architecture roles.
- [ ] Create ADR registry with status, owner, context, decision, consequences, and links to tests.
- [ ] Add threat models for Open Finance APIs, TPP onboarding, agent memory, and model/tool execution.
- [ ] Add architecture conformance tests for module boundaries and banned dependencies.
- [ ] Add CI workflows for Maven, npm, IaC validation, container scans, and documentation link checks.
- [ ] Create release checklist aligned to CAB, CEC, risk, audit, and compliance sign-off.

## Completed Evidence Log

- 2026-07-02: `identity-access/party-data-service` added `ApiSecurityConfig`, `OpenFinanceJwtAuthenticationConverter`, and `JwtClaimAuthorizationManager` to enforce stateless JWT resource-server gates for `/internal/sca/**`, `/internal/keycloak/provision`, `/souq/tpps/**`, and `/open-banking/v3.1/aisp/accounts`. Tests cover unauthenticated access, wrong identity family, missing scope, issuer, audience, expiry, client binding, and fail-closed decoder configuration.
- 2026-07-04: `ai-patterns` added `AgentFteCatalog` and expanded the employed workforce to 10 Agent-FTEs. Tests cover catalogue size, Agents 6-10 requested specialisms, Agent5 SRE/DORA collaboration with Agent7, onboarding of 10 memory profiles, and seeded identities for Agents 6-10.
