# OPF-23: JVM, 12-Factor & Container Capacity Hardening Architecture

This document records the production runtime hardening baseline for [GitHub Issue #10](https://github.com/COPUR/OPF_Agentive_Platform_V4/issues/10), aligned with [Architecture Quality Review V4](../architecture_quality_review_v4.md) and [Non-Functional Requirements V4](../non_functional_requirements_v4.md) (`NFR-5`, `NFR-6`).

## 1. Microservice T-Shirt Classification & Bounded Capacity Matrix

Target cluster container limits (`CPU / Mem Limit`) and `JAVA_TOOL_OPTIONS` (`GC Profile`) below align deployment runbooks (`OPF-11`, `OPF-20`, `OPF-21`); on JDK 21 use `-XX:+UseZGC -XX:+ZGenerational`, whereas JDK 26 (`OPF-18`) uses `-XX:+UseZGC` directly. All 5 Spring Boot services expose `/actuator/health`, `/actuator/health/liveness`, and `/actuator/health/readiness` via `KubernetesHealthProbesController` (`@ConditionalOnProperty("management.endpoint.health.probes.enabled")`, avoiding `spring-boot-starter-actuator:3.2.3` `CVE-2026-22733` until `OPF-18` upgrades to Boot `4.1.2`) and bind runtime `opf.*.capacity.*` Spring beans (`PartyCapacityConfig`, `AclCapacityConfig`, `MediatorCapacityConfig`, `CognitiveCapacityConfig`, `FteCapacityConfig`).

| Microservice | Class | CPU / Mem Limit | GC Profile | Servlet / Accept Queue | Domain / Dependency Concurrency Bounds |
|---|---|---|---|---|---|
| `party-data-service` | Regulated Identity & Consent (`M`) | `1000m` / `1024Mi` | Generational ZGC (`-XX:+UseZGC -XX:MaxRAMPercentage=75.0`) | Tomcat max `128`, min-spare `16`, accept-count `100`, conn-timeout `5s` | Virtual threads `true`, Mongo pool max `40` (`MONGO_MAX_POOL_SIZE` via `PartyCapacityConfig`) |
| `mediator-layer` | Outbox & Event Mediation (`M`) | `1000m` / `1024Mi` | Generational ZGC (`-XX:+UseZGC -XX:MaxRAMPercentage=75.0`) | Tomcat max `128`, min-spare `16`, accept-count `100`, conn-timeout `5s` | Kafka listener concurrency `3`, Hikari max pool `20`, outbox workers `8` (`MediatorCapacityConfig`) |
| `anti-corruption-layer` | BaaS Provider ACL (`M`) | `1000m` / `1024Mi` | G1GC (`-XX:+UseG1GC -XX:MaxGCPauseMillis=100 -XX:MaxRAMPercentage=75.0`) | Tomcat max `128`, min-spare `16`, accept-count `100`, conn-timeout `5s` | Provider timeout `2s`, Silver-copy max-age `5m`, bulkhead max `32` concurrent calls (`AclCapacityConfig`) |
| `cognitive-layer` | Orchestration & Temporal Gateway (`M`) | `1000m` / `1024Mi` | Generational ZGC (`-XX:+UseZGC -XX:MaxRAMPercentage=70.0`) | Tomcat max `128`, min-spare `16`, accept-count `100`, conn-timeout `5s` | Temporal target externalized (`TEMPORAL_TARGET`), max workflow threads `200` (`CognitiveCapacityConfig`) |
| `ai-patterns` | Agent-FTE & LLM Runtime (`L`, isolated pool) | `1500m` / `1536Mi` | Generational ZGC (`-XX:+UseZGC -XX:MaxRAMPercentage=70.0`) | Tomcat max `64`, min-spare `8`, accept-count `50`, conn-timeout `10s` | Managed virtual-thread WebSocket dispatch + `Semaphore` bulkhead `16` (`AgentFteWebSocketHandler`), Kafka concurrency `3`, Temporal max concurrent activities `10` (`FteCapacityConfig`) |

## 2. Workload Isolation & Backpressure Controls
- **No AI Starvation of Regulated APIs:** `ai-patterns` caps servlet threads (`64`) and WebSocket virtual-thread fan-out via a `Semaphore` bulkhead on a managed virtual-thread `ExecutorService` (`DisposableBean.destroy()` drains in-flight tasks) in `AgentFteWebSocketHandler` with per-session serialized `sendFrame`, returning structured `{"type":"BACKPRESSURE", ...}` rejections instead of spawning unmanaged virtual threads under burst load.
- **Structured Logging (No Raw Console/Tokens):** Removed all `System.out|err.print*` and `.printStackTrace()` calls across `ai-patterns`, `cognitive-layer` (`Workflow.getLogger` in Temporal deterministic workflows), and `opf-nebras-java-sdk` (`java.util.logging.Logger`, avoiding raw DPoP token dumps).

## 3. 12-Factor Compliance Summary

| Factor | Implementation in V4 Services |
|---|---|
| I. Codebase | Single multi-module Maven/Node monorepo with 6 independently buildable Java artifacts. |
| II. Dependencies | Explicit Maven coordinates in module `pom.xml` files with BOM alignment and zero unapproved cross-module deps. |
| III. Config | Every runtime `application.yml` externalizes ports, URIs, Temporal targets, Kafka concurrency, and timeouts via `${ENV_VAR:default}`. |
| IV. Backing Services | MongoDB (`MONGODB_URI`), Temporal (`TEMPORAL_TARGET`), Kafka, and JDBC pools bound via externalized env URIs and timeouts. |
| V. Build, Release, Run | Verified via immutable build artifacts, JaCoCo >=86% gates, and CI validator `scripts/validate_service_capacity_12factor.py`. |
| VI. Processes | Stateless Spring services; WebSocket active-session tracking isolated per pod with graceful drain. |
| VII. Port Binding | Explicit `${SERVER_PORT:...}` per microservice (`8081`–`8085`). |
| VIII. Concurrency | Explicit virtual-thread flag, bounded Tomcat threads/connections/accept-count, Kafka concurrency, Hikari/Mongo pool limits, and WebSocket bulkhead. |
| IX. Disposability | `server.shutdown: graceful`, `spring.lifecycle.timeout-per-shutdown-phase: ${SHUTDOWN_TIMEOUT:30s}`, and Kubernetes liveness/readiness probes enabled (`management.endpoint.health.probes.enabled: true`). |
| X. Dev/Prod Parity | Identical `application.yml` structure across local and cluster profiles; cluster overrides injected exclusively by env vars. |
| XI. Logs | Stdout structured pattern with W3C `%X{traceId:-},%X{spanId:-}`, zero file appenders, and CI ban on `System.out|err` / `printStackTrace`. |
| XII. Admin Processes | One-off administrative seeding (`AgentIdentitySeeder`) executes idempotently on `ApplicationReadyEvent` using SLF4J structured audit logs. |
