# OPF_Agentive_Platform_V4 Leading Technology HLD Revision Script

Audience: CEC/CIO, Lead/Principal Architect, architecture review board, product, engineering, risk, compliance, internal audit, and platform leads.

Core takeaway: OPF_Agentive_Platform_V4 is a gateway-controlled, workflow-driven, agent-enabled Open Finance platform. The revised deck is technology oriented, uses rendered PUML diagrams as architecture evidence, and adds industrial impact, Codex enablement, and ROI instrumentation.

Sources used: README.md; docs/system_architecture_v4.md; docs/technology_architecture_v4.md; docs/api_and_ai_anatomy_v4.md; docs/data_architecture_v4.md; docs/hld_document_v4.md; docs/refactor_gap_report.md; docs/gap_todo_v4.md; docs/api/opf-agentive-platform-v4-api-contract-v0.1.0-openapi-3.1.yaml; PlantUML catalogue under docs/diagrams; rendered SVG catalogue under docs/diagrams/rendered; infrastructure/sandbox/docker-compose.yml; OpenAI Codex manual fetched 2026-07-04 through openai-docs helper.

## Slide 1: Opening

This revised deck is deliberately more technical. It treats the PUML diagrams, OpenAPI contract, module boundaries, sandbox topology, and Codex delivery controls as the core evidence. The narrative is still suitable for a CEC or architecture review, but the center of gravity is now HLD technology.

## Slide 2: Technology thesis

The platform should be evaluated through four enforced boundaries: gateway, identity, workflow, and core protection. If a request does not cross these boundaries with evidence, it is not production-ready for regulated Open Finance.

## Slide 3: C4 context

The context diagram makes the boundary visible. TPP developers, customers, internal reviewers, and AI/MCP clients are outside the platform. Kong, identity, cognitive workflows, mediator, and ACL sit inside the boundary. BaaS provider core services, IdP, and tooling remain external dependencies.

## Slide 4: Container HLD

The container view ties runtime modules to routes and stores. It shows the Vite portal, Next.js shells, Nebras MCP server, Java SDK, Kong, cognitive layer, identity-access, ai-patterns, mediator, ACL, and the supporting runtime services.

## Slide 5: Component HLD

The component diagram proves that several controls exist in code. Identity-access contains the JWT resource-server path and consent/TPP services. Cognitive-layer uses use-case and workflow ports. ai-patterns contains agent dispatch, sanitizer, memory, and cost surfaces. The remaining gap is production wiring and adapters.

## Slide 6: OpenAPI control surface

The OpenAPI contract is not just documentation. It is the executable control surface for gateway policy, token claims, scopes, identity families, catalogue metadata, API documentation, and CI validation.

## Slide 7: Account access sequence

The sequence diagram shows how AISP account access should execute: gateway request, consent validation, cognitive controller, use-case boundary, workflow port, local or Temporal adapter, and eventually mediator plus ACL for BaaS-provider-backed execution.

## Slide 8: State machine

Consent and TPP admission are state machines. The implemented service has useful lifecycle logic, but production needs durable state, audit indexing, and replay-safe events.

## Slide 9: TPP onboarding

TPP onboarding is a technology workflow, not just a form. It connects portal application, reviewer decision, evidence capture, audit, IdP client provisioning, and future entitlement or metering.

## Slide 10: Developer portal architecture

The portal architecture must align UI screens, OpenAPI source, SDK/MCP documentation, route ownership, and gateway policies. The current Vite portal is implemented; the Next.js shells are separate presentation surfaces that still need route hardening.

## Slide 11: AI cognitive architecture

The AI runtime is a governed execution path. It includes gateway policy, sanitizer, Agent3Scoper, Temporal workflows, memory bank, token budget control, and deterministic fallback. It should never be presented as an uncontrolled model invocation.

## Slide 12: Codex AI-DLC control plane

The revised Codex slide is technology-oriented. Codex should be used as an engineering control plane: AGENTS.md for repo rules, skills for repeatable workflows, MCP for tool and context integration, hooks for policy and evidence, permissions for sandboxing, subagents for parallel reviews, memories for local recall, and governance APIs for analytics and audit.

## Slide 13: MCP Nebras sequence

The MCP sequence diagram makes the prototype boundary explicit. Tool discovery and local tool handlers exist, but backend integration is still target-state for consent and PISP. Tool outputs must be treated as memory input and revalidated before future tool calls.

## Slide 14: Data and workflow backbone

The next hardening tranche is data and workflow. Temporal needs worker registration, retries, and visibility. Consent and TPP state need durable Mongo persistence. The semantic-cache app path now exists; production still needs the pgvector adapter, trust scoring, and persisted trace/epoch telemetry. Kafka needs outbox and DLQ. Mediator and ACL need real payment execution state.

## Slide 15: Deployment topology

The deployment view separates what the sandbox proves from what production still needs. Docker Compose contains the richer local topology. OpenShift manifests are a smaller baseline. The production ADR must reconcile ROSA/OpenShift language with EKS Terraform drift and add operational controls.

## Slide 16: Security and observability gates

Security and observability need to become release gates. FAPI/CAAP, mTLS, DPoP, SCA evidence, correlation IDs, Temporal visibility, Kafka DLQ, DR/BCP, and reusable control evidence should be enforced in CI/CD and architecture governance.

## Slide 17: Technology ADRs

The build-out should not proceed on assumptions. Six ADRs need owners: gateway control plane, identity split, deployment platform, data stores, AI guardrails, and payment backbone.

## Slide 18: Implementation truth

The implementation is a good architecture slice. It has test evidence, account access, consent, TPP admission, JWT gates, OpenAPI, portal, local AI adapters, and diagrams. The release blockers are specific: DPoP, mTLS, Kong parity, persistence, outbox, PISP, observability, DR, ADRs, and threat models.

## Slide 19: Technical roadmap

The roadmap hardens runtime slices before expanding API scope. Start with executable local mode, then gateway and identity, then data backbone, then payment and core integration, then production operations.

## Slide 20: Decision ask

The decision ask is to approve the HLD, assign technical ADR owners, and make production hardening gates mandatory. The platform can proceed, but only with explicit ownership and evidence.

## Slide 21: AI analogy briefing

The strongest analogy is not autopilot. It is an industrial control system. Kong is the traffic controller, identity and consent are safety interlocks, Temporal is the production scheduler, observability is the quality lab, and Codex is the engineering exoskeleton that makes architecture work repeatable.

## Slide 22: Industrial effects

The industrial effect is a bank-grade API product factory. Partner onboarding, compliance evidence, core modernization, and engineering delivery all shift from bespoke effort to repeatable workflows that can be governed and measured.

## Slide 23: Codex enablement map

Codex turns architecture work into repeatable technology workflows. AGENTS.md controls repo conventions, skills package workflows, MCP brings approved tools and context, hooks enforce lifecycle checks, permissions restrict access, subagents parallelize review, and governance APIs make adoption and auditability measurable.

## Slide 24: Codex ROI model

The ROI model should be measured, not invented. Codex returns value through delivery cycle time, rework avoidance, audit evidence reuse, and platform leverage. Annualized return equals hours avoided times loaded engineering rate plus avoided rework and audit prep, minus operating cost.

## Slide 25: ROI instrumentation and leadership close

The return should be proven with telemetry: Codex adoption and review impact, delivery flow, contract quality, evidence reuse, and operational risk. The close is to fund the hardening work where return can be measured.

## Slide 26: Semantic cache is now a deterministic reuse gate

Use this as the implementation update for AI economics and safety. Semantic cache is a deterministic gate between AI Security and model routing. It reduces repeated model work only when policy, privacy, freshness, and similarity checks pass, and it records miss, stale, bypass, write-rejected, and stored decisions for audit and cost measurement.
