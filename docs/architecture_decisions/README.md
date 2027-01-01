# Architecture Decision Registry V4

This registry is the durable decision index for OPF_Agentive_Platform_V4. Every architecture-significant change must add or update an ADR and link to the HLD, LLD, diagrams, tests, CI evidence, and Jira/Confluence approval chain.

| ADR | Status | Owner | Decision |
|---|---|---|---|
| [ADR-0001](adr-0001-agentive-opf-sdlc-v4.md) | Accepted | Agent2, Agent4, Front Deployed Engineer | Use a Temporal-backed agentive SDLC workflow from Jira PRD/BRD to Confluence-published delivery evidence. |
| [ADR-0002](adr-0002-w3c-traceability-v4.md) | Accepted | Agent1, Agent5, Agent7 | Use W3C trace context as the cross-tool evidence spine for OPF delivery and runtime records. |
| [ADR-0003](adr-0003-devsecops-hitl-publication-v4.md) | Accepted | Agent4, Agent7, Front Deployed Engineer | Gate CI/CD, Slack collaboration, Jira HITL approvals, and Confluence publication before environment promotion. |
| [ADR-0004](adr-0004-agent-economics-and-prompt-optimization-v4.md) | Accepted | Agent5, Agent7, Front Deployed Engineer | Govern Agent-FTE token economics and prompt optimization through replicated harness policy, model routing, budget caps, and HITL escalation rather than a central optimizer SPOF. |
| [ADR-0005](adr-0005-ai-native-bibles-and-agent-governance-v4.md) | Accepted | Agent3, Agent5, Agent7, Front Deployed Engineer | Treat `docs/ai-native-pillars.md` and `docs/ai-native.md` as paired canonical AI-native bibles for strategy and runtime communication controls. |
| [ADR-0006](adr-0006-probabilistic-deterministic-sandwich-v4.md) | Accepted | Agent3, Agent6, Agent7, Front Deployed Engineer | Convert probabilistic model output into accepted, deterministic fallback, or HITL-required behavior before memory writes or regulated side effects. |
| [ADR-0007](adr-0007-deterministic-reuse-semantic-cache-gate-v4.md) | Accepted | Agent5, Agent8, Agent3, Front Deployed Engineer | Use a first-class semantic-cache gate between AI Security screening and model routing for deterministic reuse, privacy scoping, freshness checks, and cost telemetry. |
| [ADR-0008](adr-0008-baas-provider-acl-account-query-v4.md) | Accepted | Agent6, Agent7, Agent9, Front Deployed Engineer | Use typed DDD/hexagonal ACL account-query slices with deterministic business deny, technical silver-copy fallback, trace/epoch evidence, and an 86% JaCoCo gate. |
| [ADR-0015](../adr/ADR-0015-spring-boot-4-1-modernization-and-wave2.md) | Accepted | OPF Architecture Squad | Standardize all 6 JVM modules on Java 25 LTS (`--release 25`), Spring Boot `4.1.3`, Jackson 3 (`tools.jackson`), modular starters, Hibernate 7, Spring Kafka 4, and SHA-pinned CI + `maven-enforcer-plugin`. |
| [ADR-0016](adr-0016-ozone-connect-api-hub-ip-allowlist-v4.md) | Accepted | OPF Architecture Squad | Enforce layered Nebras API Hub egress IP allowlisting (`20.233.146.165` pre-prod, `20.233.220.125` prod), real peer IP checks, origin isolation, API Hub C4 identity pinning, and idempotent Security Validation tests 1–4 (`OPF-141`). |
| [ADR-0017](adr-0017-project-aperta-cross-border-interoperability-roadmap-v4.md) | Accepted | OPF Architecture Squad | Map BIS Innovation Hub & CBUAE Project Aperta cross-border consent, identity (GLEIF LEI/vLEI, OpenID Federation), and payment-initiation differences to OPF V4 hexagonal extension points while enforcing a fail-closed specification-before-implementation gate (`OPF-77`). |
| [ADR-0018](adr-0018-tpp-sandbox-local-o3-postman-functions-v4.md) | Accepted | OPF Architecture Squad | Replace deprecated hosted Nebras O3 Utilities with local Java 25 JCA cryptographic functions (`PS256` PAR Request Object JWT, `private_key_jwt` Client Assertion, `RSA-OAEP-256` + `A256GCM` nested Encrypted PII), `opf-nebras-java-sdk` `NebrasLocalO3Toolkit`, and a secret-free local Postman collection (`OPF-142`). |

## ADR Template

Each ADR must include:

- Status: proposed, accepted, superseded, or rejected.
- Date.
- Owner and approvers.
- Context.
- Options considered.
- Decision.
- Consequences.
- Security, compliance, resilience, and data impacts.
- Test and CI evidence.
- Documentation, diagram, Jira, Slack, Confluence, and traceability links.
