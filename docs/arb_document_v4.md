# Architecture Review Board (ARB) Submission
**Project:** OPF_Agentive_Platform_V4

## 1. Problem Statement
Provider core-banking interfaces are too tightly coupled to satisfy immediate CBUAE Open Finance capabilities without a governed OPF facade, typed ACL, consent boundary, evidence spine, and AI-native delivery controls.

## 2. Proposed Architecture
![Container Diagram](diagrams/rendered/C4_Container_v4.svg)

![AI-Native Bible Governance](diagrams/rendered/AI_Native_Bible_Governance_v4.svg)

![Probabilistic to Deterministic Sandwich Model](diagrams/rendered/Probabilistic_Deterministic_Sandwich_Model_v4.svg)

![Agent ADM/SDLC Role Sequence](diagrams/rendered/Agent_SDLC_ADM_Role_Sequence_v4.svg)

## 3. Trade-offs & Tech Debts
- **Tech Debt:** Maintaining duplicate data in the Silver Copy DB.
- **Mitigation:** Strict CDC (Change Data Capture) polling via Kafka.
- **Trade-off:** High operational complexity using Temporal and Kafka together, offset by extreme reliability during system failures.
- **ARB Decision 001 - Autonomous Ingestion:** Approved the use of `AgentIngestionKafkaListener` to autonomously trap webhooks, acknowledging the risk of LLM loop triggers. Mitigated via strict `FteCostOptimizer` budgets.
- **ARB Decision 002 - Real-Time Streaming:** Approved the derogation of standard REST patterns in favor of Spring WebSockets and portal reconnect semantics to support streaming LLM chat.
- **ARB Decision 003 - IAM Decoupling:** Mandated 12-Factor `WebClient` usage for external Git/Jira traffic to prevent credentials from ever leaking into Temporal workflow states.
- **ARB Decision 004 - API Resource Server Gates:** Approved identity-access stateless JWT enforcement for issuer, audience, scope, identity type, expiry, and client binding through Spring Security. Kong-level policy parity, DPoP proof validation, and mTLS rollout remain mandatory hardening gates before production.
- **ARB Decision 005 - Agentive SDLC Evidence Workflow:** Accepted `SdlcArchitectureWorkflow` as the durable Jira PRD/BRD-to-production evidence line. It must generate ADRs, HLD/LLD, TDD plans, W3C traceability, DevSecOps gates, Slack collaboration summaries, Jira HITL approval tasks, Confluence publication manifests, and deployment memory/skill updates before production promotion.
- **ARB Decision 008 - BaaS Provider ACL Account Query Slice:** Accepted the typed DDD/hexagonal ACL pattern for BaaS provider account access: primary use-case port, application service, provider/silver-copy/audit secondary ports, business-deny/technical-fallback taxonomy, trace/epoch evidence, and 86% JaCoCo gate.
- **ARB Decision 006 - Agent Economics And Prompt Optimization:** Accepted ADR-0004. Prompt optimization must be implemented as replicated harness/gateway policy with deterministic fallback and model routing, not a single central optimizer LLM provider. Agent-FTE token spend must be trace-linked and reviewable by CEC, ARB, CAB, finance, risk, and compliance.
- **ARB Decision 007 - AI-Native Bible Governance:** Accepted ADR-0005. `docs/ai-native-pillars.md` and `docs/ai-native.md` are mandatory paired bibles for AI-native strategy and runtime communication controls. AI/agent/MCP/memory changes must review both.
- **ARB Decision 008 - Agent Demand Timing And ADM/SDLC Sequencing:** Accepted the eager-demand, on-demand, and load-demand Agent-FTE activation model and the ADM/SDLC role sequence as HLD controls for agent workforce planning, evidence production, and operating-model governance.
- **ARB Decision 009 - Probabilistic-to-Deterministic Sandwich Control:** Accepted ADR-0006. The sandwich model is the required deterministic exit from model reasoning. `ModelAgnosticHarness` may use probabilistic inference, but memory persistence, side effects, and evidence publication must pass accepted/degraded/HITL decision logic.

## 4. Compliance & Security Gates
- Protected API requests now require bearer JWT claim gates in identity-access. DPoP-bound OAuth2 proof validation is still required before regulated production release.
- PII must be sanitized before model or memory use. Current implementation has first-pass `AiDataSanitizer` and `Agent3Scoper`; irreversible token mapping and structured classification remain backlog items.
- pgvector ensures agentic RAG outputs comply with PCI-DSS.
- ADRs are indexed in [Architecture Decision Registry](architecture_decisions/README.md). Slack is informational only; Jira remains the HITL approval ledger for production, architecture exceptions, and skill/memory changes.
- Architecture quality status is tracked in [Architecture Quality Review](architecture_quality_review_v4.md). Current code establishes the direction and now includes a typed ACL account-query slice; production approval still requires additional 12-factor, repo-wide coverage, JVM, observability, and economics hardening.
- AI-native strategy and runtime communication controls are governed by [AI-Native Architecture Pillars Bible](ai-native-pillars.md) and [AI-Native MCP Agent Communication Bible](ai-native.md).
- AI output cannot directly create provider calls, deployment changes, memory skill promotions, or approval evidence. The sandwich analyzer must record accepted, degraded, or HITL-required outcomes with trace and epoch evidence.
