# Architecture Review Board (ARB) Submission
**Project:** OPF-Agentive-Platform-V3

## 1. Problem Statement
Legacy banking interfaces are too tightly coupled to satisfy immediate OpenFinance capabilities required by UAE Central Bank regulations.

## 2. Proposed Architecture
![Container Diagram](diagrams/rendered/C4_Container_v3.svg)

## 3. Trade-offs & Tech Debts
- **Tech Debt:** Maintaining duplicate data in the Silver Copy DB.
- **Mitigation:** Strict CDC (Change Data Capture) polling via Kafka.
- **Trade-off:** High operational complexity using Temporal and Kafka together, offset by extreme reliability during system failures.
- **ARB Decision 001 - Autonomous Ingestion:** Approved the use of `AgentIngestionKafkaListener` to autonomously trap webhooks, acknowledging the risk of LLM loop triggers. Mitigated via strict `FteCostOptimizer` budgets.
- **ARB Decision 002 - Real-Time Streaming:** Approved the derogation of standard REST patterns in favor of Spring WebSockets and portal reconnect semantics to support streaming LLM chat.
- **ARB Decision 003 - IAM Decoupling:** Mandated 12-Factor `WebClient` usage for external Git/Jira traffic to prevent credentials from ever leaking into Temporal workflow states.
- **ARB Decision 004 - API Resource Server Gates:** Approved identity-access stateless JWT enforcement for issuer, audience, scope, identity type, expiry, and client binding through Spring Security. Kong-level policy parity, DPoP proof validation, and mTLS rollout remain mandatory hardening gates before production.

## 4. Compliance & Security Gates
- Protected API requests now require bearer JWT claim gates in identity-access. DPoP-bound OAuth2 proof validation is still required before regulated production release.
- PII must be sanitized before model or memory use. Current implementation has first-pass `AiDataSanitizer` and `Agent3Scoper`; irreversible token mapping and structured classification remain backlog items.
- pgvector ensures agentic RAG outputs comply with PCI-DSS.
