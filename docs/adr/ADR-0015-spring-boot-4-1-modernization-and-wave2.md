# ADR-0015: Spring Boot 4.1.2 Modernization (OPF4-US-014) & Wave 2 Trend Alignment

**Status:** proposed (Pending PO Acceptance) · **Date:** 2026-12-02

**Context.** `OPF_Agentive_Platform_V4` currently runs Spring Boot `3.2.3` (`<java.version>21</java.version>`) across all 6 Maven modules (`OPF4-US-013`). Enterprise standards (`ADR-0012` rev 0.5, `ADR-0022`, `ADR-0023`, `ADR-0025`) standardize JVM services on **Java 26 + Spring Boot 4.1.2**, Jackson 3 (`tools.jackson`), Spring Modulith transactional outbox, OpenTelemetry W3C `traceparent`, FAPI2/DPoP, Kafka 4.3.2 KRaft + Strimzi 1.3.1, SHA-pinned supply chain gates, and Human-in-the-Loop (HITL) advisory governance.

**Decision.**
1. **`OPF4-US-014` Runtime Target:** Upgrade `OPF_Agentive_Platform_V4` parent/module POMs from Spring Boot `3.2.3` to **Spring Boot `4.1.2`** on **Java 26** (`<release>26</release>`) with JEP 491 unpinned virtual threads enabled across MVC and mediator workers.
2. **Unified Jackson 3 (`tools.jackson`):** Migrate serializer/sanitizer/DTO bindings from legacy `com.fasterxml.jackson` packages to `tools.jackson.databind` cleanly during the Boot `4.1.2` bump so `cognitive-layer`, `anti-corruption-layer`, `mediator-layer`, and `opf-nebras-java-sdk` share one JSON runtime.
3. **Wave 2 Runtime & Architectural Priorities:**
   - **Outbox & Kafka 4.3.2 KRaft (`OPF4-US-007`):** Standardize `mediator-layer` on Spring Modulith outbox persistence + Strimzi `1.3.1` (`RF=3`, `min.insync.replicas=2`, atomic DB idempotency, `<topic>.<group>.dlt`).
   - **FAPI2 / DPoP + Kong/Keycloak mTLS (`OPF4-US-002`):** Enforce RFC 9449 DPoP + PKCE S256 + JARM/JWE across live Kong/Keycloak test gates.
   - **Observability & Policy-as-Code (`OPF4-US-009`):** End-to-end W3C `traceparent`, CycloneDX SBOM + SLSA provenance in CI, `cvedetector` (`CRITICAL/KEV=0`), and `HIGH` CVE SLA enforcement.
   - **Agentic Governance (`OPF4-US-004`, `OPF4-US-012`):** All LLM/SLM outputs remain strictly schema-validated advisory proposals inside deterministic Java/TypeScript harnesses; irreversible legal/payment/production changes require Jira HITL approval.

**Consequences.** Unlocks native Java 26 `--release 26` bytecode, retires pre-4.x Boot technical debt ahead of open-source EOL windows, and keeps `domain/**` free of Spring/Jackson imports.
