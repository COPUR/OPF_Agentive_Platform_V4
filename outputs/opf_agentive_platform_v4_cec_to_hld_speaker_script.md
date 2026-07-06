# OPF_Agentive_Platform_V4 CEC to HLD Speaker Script

Audience: CEC/CIO, architecture review board, product, engineering, risk, compliance, internal audit, and platform leads.

Core takeaway: OPF_Agentive_Platform_V4 should be presented as a governed Open Finance operating model with an HLD, evidence, and release hardening plan, not as a technology-only prototype.

Sources used: README.md; docs/refactor_gap_report.md; docs/gap_todo_v4.md; docs/hld_document_v4.md; docs/api_and_ai_anatomy_v4.md; docs/technology_architecture_v4.md; docs/data_architecture_v4.md; docs/deployment_plan_v4.md; docs/arb_document_v4.md; docs/cab_document_v4.md; docs/api/opf-agentive-platform-v4-api-contract-v0.1.0-openapi-3.1.yaml; PlantUML catalogue under docs/diagrams and rendered SVG catalogue under docs/diagrams/rendered; infrastructure/sandbox/docker-compose.yml.

## Slide 1: Opening

Today I am presenting OPF_Agentive_Platform_V4 as a CEC-to-HLD architecture review. The core message is simple: this is not only an API project. It is an operating model for regulated Open Finance, partner onboarding, evidence-driven governance, and AI-assisted delivery. The ask is to align on the target architecture, the release sequence, and the hardening gates before production.

## Slide 2: Executive decision

The recommended decision is to approve one governed API platform for two API businesses. Regulated Open Finance should launch first because it forces the strongest controls: consent, identity, audit, gateway enforcement, and evidence. Direct-to-partner APIs then reuse the same operating model, instead of creating a parallel channel with weaker governance.

## Slide 3: Problem framing

The constraint is not only how to expose APIs. The real problem is how to expose them with regulatory confidence while protecting the BaaS provider core and giving partners a usable onboarding path. That is why V4 separates gateway control, identity, consent, cognitive orchestration, mediator integration, and evidence.

## Slide 4: Operating model

The platform needs a three-party operating model. Partner channel owns the relationship. Product owners own API purpose and business priority. API management owns the control plane. All three work from one catalogue, one entitlement ledger, and one evidence trail.

## Slide 5: Target HLD

At HLD level, the platform is a set of controlled boundaries. Consumers enter through portals and gateway. Identity and consent gates decide who can do what. Cognitive and Temporal workflows coordinate long-running decisions. The mediator and anti-corruption layer translate to BaaS provider APIs without exposing provider internals directly.

## Slide 6: Gateway and control plane

Kong should become the enforced front door. The control plane registers APIs, attaches plans, and enforces policies at runtime. Metering should be OpenMeter-style: usage, entitlement, quality, cost, and partner plan must all be recorded so regulated and commercial APIs can be managed from the same evidence base.

## Slide 7: Identity boundary

The identity architecture deliberately separates portal identity from regulated API identity. Portal identity is for administrators, workflow users, and onboarding. Regulated API identity is for TPP and LFI access and must remain CAAP/OIDC/FAPI-aligned with token binding, consent, SCA, mTLS, and DPoP proofing.

## Slide 8: Security and compliance

The implementation already has useful service-side security gates and a consent lifecycle. But regulated production needs more than that. The hardening gates are DPoP validation, gateway policy parity, mTLS enforcement, durable consent and audit persistence, DR/BCP runbooks, SLO evidence, and structured data-protection controls.

## Slide 9: Agentive AI architecture

The AI architecture uses a sandwich pattern. The model layer performs inference and caching. The cognitive layer coordinates Temporal workflows and MCP tools. The harness layer enforces guardrails, data scoping, memory trust, and kill switches. The same pattern supports AI-DLC: AI can accelerate ADRs, threat models, contracts, runbooks, and evidence packs, but governance stays in git.

## Slide 10: Data architecture

The data path should be sequenced. The current baseline supports account access, consent, TPP admission, sandbox vector cache, and memory prototypes. The next step is durable consent and audit persistence, followed by mediator outbox, payment state, CDC, and production-grade lineage. The ADR should decide Ireland-region deployment and the production data tier clearly.

## Slide 11: Developer portal

The developer portal and partner portal are the experience layer for the control model. A TPP should discover APIs, apply, be reviewed, receive credentials and entitlements, consume APIs, and be metered from a single lifecycle. This is where partner channel, product ownership, and API management meet.

## Slide 12: Cloud and stack

The platform baseline should be explicit. Regulated service paths stay Java and Spring Boot. Portals and MCP are TypeScript. Python is the right target for model ops, guardrail services, and AI-DLC automation. The open architecture decision is the production Kubernetes path: the repo mentions ROSA and also contains EKS-style Terraform, so the production path must be reconciled.

## Slide 13: Observability and evidence

Observability must serve two purposes. First, it must explain service health across gateway, identity, consent, workflow, mediator, and core integration. Second, it must generate evidence for risk and audit. The rule is that every material control should produce an event, a test, a dashboard, and a release artifact.

## Slide 14: Implementation truth

The repo is a credible prototype and architectural baseline. It is not a production claim. Implemented work includes account-access boundaries, consent lifecycle, TPP admission and provisioning, JWT gates, local AI adapters, SDK and MCP shapes, and sandbox services. Production readiness still needs DPoP, mTLS, Kong policy parity, durable persistence, outbox, expanded APIs, observability, DR, ADRs, and threat models.

## Slide 15: Roadmap

The roadmap starts with executable baseline and contract alignment, then moves into security and identity hardening, data and workflow backbone, and finally production platform evidence. Regulated Open Finance and TPP-as-a-Service should launch first because they create the strongest reusable controls. Direct-to-partner commercial APIs expand after those controls are proven.

## Slide 16: Decisions requested

The meeting should approve the HLD direction and assign owners for six ADRs: identity boundary, gateway model, data tier, region and platform, API ownership, and AI controls. These ADRs make trade-offs visible and prevent later teams from making inconsistent local decisions.

## Slide 17: Criteria coverage

This optional appendix maps the deck to the expected skill sets. Technically, it covers regulated Open Finance, gateway, identity, metering, cloud, observability, governance, AI-DLC, and enterprise decisioning. Communicationally, it shows the architecture as business value, risk control, delivery sequence, and clear ADR ownership.

## Slide 18: Semantic cache is now a deterministic reuse gate

This update makes the AI economics control explicit. Semantic cache is not hidden inside a model provider. It is a deterministic gate after AI Security and before model routing. HIT, MISS, STALE, BYPASS, WRITE_REJECTED, and STORED decisions become evidence, and side-effect or HITL paths cannot poison the cache.
