# ADR-0015: Spring Boot 4.1.3 & Java 25 LTS Modernization (OPF4-US-014)

**Status:** Accepted · **Date:** 2026-12-02 (Updated & Accepted 2026-12-13)

**Owners & Approvers:** OPF Architecture Squad (Application, Technology, Data, and DevSecOps Architects) · HITL Approver: Engineering Lead / PO

**Context.** `OPF_Agentive_Platform_V4` previously ran Spring Boot `3.2.3` (`<java.version>21</java.version>`) across all 6 Maven modules (`OPF4-US-013`). Enterprise standards (`ADR-0001`–`ADR-0008`) and the owner LTS policy (12 Dec 2026: always target the latest shipped Java LTS rather than non-LTS intermediate releases) standardize JVM services on **Java 25 LTS (`--release 25`, classfile major `69`)** with **Spring Boot `4.1.3`** (Spring Framework `7.0.11`), modular starters, Jackson 3 (`tools.jackson.databind`), Hibernate `7.4.15.Final`, Spring Kafka `4.1.3` (`@RetryableTopic` / `@BackOff` / `.dlt`), OpenTelemetry W3C `traceparent`, FAPI2/DPoP, Kafka 4.2.2/4.3.2 KRaft + Strimzi, SHA-pinned CI supply-chain gates, and `maven-enforcer-plugin`.

**Decision.**
1. **`OPF4-US-014` Runtime Target (`OPF-18`, `OPF-18.9`, `OPF-18.10`):** Upgrade `OPF_Agentive_Platform_V4` parent and module POMs from Spring Boot `3.2.3` to **Spring Boot `4.1.3`** on **Java 25 LTS** (`--release 25`, `temurin` 25 in CI) with JEP 491 virtual threads enabled where configured and zero non-LTS `--release 26` drift enforced by `scripts/validate_java_lts_boot4.py`.
2. **Modular Starters & Property Safety (`OPF-18.4`, `OPF-18.8`):** Adopt Spring Boot 4 modular starters (`spring-boot-starter-webmvc`, `spring-boot-starter-webmvc-test`, `spring-boot-starter-security-oauth2-resource-server`) enforced via `FORBIDDEN_CLASSIC_STARTERS`, and centralize configuration behind one `@Validated @ConfigurationProperties` loader per module with `spring-boot-properties-migrator` checks.
3. **Unified Jackson 3 (`tools.jackson`, `OPF-18.3`):** Migrate serializer/sanitizer/DTO bindings from legacy `com.fasterxml.jackson.databind` packages to `tools.jackson.databind` cleanly (`McpToolExecutionAdmissionGate` catching `tools.jackson.core.JacksonException`), enforced in CI by `FORBIDDEN_SOURCE_IDIOMS`.
4. **Resilience, Persistence & Security Gates (`OPF-18.5`–`OPF-18.7`, `OPF-18.12`):**
   - **Security Matrix (`OPF-18.5`):** Spring Security 7 auth/RBAC/mTLS MockMvc matrix enforcing `>=90%` security package JaCoCo coverage and `>=86%` module coverage.
   - **Persistence & Messaging (`OPF-18.6`, `OPF-18.7`):** Hibernate 7 JPA PostgreSQL adapters validated via Testcontainers (`V1__mediator_payment_outbox.sql`) and Spring Kafka 4 `@EmbeddedKafka` `@RetryableTopic`/`@BackOff`/`.dlt` integration tests.
   - **CI Hardening (`OPF-18.12`):** 40-char SHA-pinned GitHub Actions, `~/.m2/repository` cache with `restore-keys`, free-only runners, and `maven-enforcer-plugin` (`[25,)`, banned legacy `javax.*` / `spring-retry` / classic `spring-boot-starter-web`), verified by `scripts/validate_ci_build_hardening.py`.

**Consequences.** Unlocks native Java 25 LTS `--release 25` bytecode, eliminates pre-4.x Boot technical debt, keeps `domain/**` free of framework/Jackson imports, and preserves deterministic rollback via tag `pre-sb4` (`2a487587`). Future Boot `4.2.1+` patch adoption (`OPF-59`) remains gated on upstream `4.2.1` release availability and full `java-tdd` + Python validator verification.
