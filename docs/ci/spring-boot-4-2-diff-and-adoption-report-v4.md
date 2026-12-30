# Spring Boot 4.1.3 -> 4.2.1 Release-Notes Diff & Feature Adoption Report (`OPF-79`)

- **Card**: `OPF-79` (Related: `OPF-59`, PR `#87` — **DO NOT MODIFY PR #87**)
- **Mapping**: `UC-OPF-03` / `OPF-FS-PLT-02` / `OPF-F-PLT-03`
- **Gherkin**: `opf/24_spring_boot_4_2_feature_adoption.feature`
- **PR #87 Breaking-Default Verdict**: **DOES NOT BLOCK** PR #87. Zero breaking defaults or removed APIs in Spring Boot `4.2.0`/`4.2.1` affect existing OPF code across all 6 modules.

## Re-Verified EL Read-Only Findings

| Finding | Verified | Repo Evidence |
| --- | --- | --- |
| PR #87 changes only version numbers in 5 `pom.xml` files + validator/test + OpenRewrite doc | Yes | `feat/opf-59-spring-boot-4-2-1` (`b7adc2c`) |
| `spring-boot-properties-migrator` declared in 5 module POMs | Yes | `ai-patterns/pom.xml`, `anti-corruption-layer/pom.xml`, `cognitive-layer/pom.xml`, `mediator-layer/pom.xml`, `identity-access/party-data-service/pom.xml` |
| `spring-kafka` used in `ai-patterns` and `mediator-layer` | Yes | `ai-patterns/src/main/resources/application.yml`, `mediator-layer/src/main/resources/application.yml` |
| `org.springframework.retry` forbidden by CI guard | Yes | `scripts/validate_java_lts_boot4.py` (`FORBIDDEN_SOURCE_IDIOMS`) |
| `observability/otel-collector-config.yaml` exists | Yes | `observability/otel-collector-config.yaml` (OTLP gRPC `4317`, HTTP `4318`) |
| `frontend-x-bank-souq/Dockerfile` exists (no Java buildpacks) | Yes | `frontend-x-bank-souq/Dockerfile` (Node 22 only) |
| No `server.forward-headers-strategy` in `application.yml` | Yes | Zero matches across all 5 `src/main/resources/application.yml` |

## Per-Item Release-Notes Diff & Adoption Matrix (`4.1.3 -> 4.2.1`)

| # | Release-Notes Item | Repo Usage | Breaks PR #87? | Decision | Evidence / Action |
| --- | --- | --- | --- | --- | --- |
| (a) | `server.forward-headers-strategy` -> `server.request.header.forwarded.*` & `X-Forwarded-Prefix` ignored by default | Not used previously | No | **ADOPT** | Set `server.request.header.forwarded.strategy: framework` and `use-prefix: false` in all 5 service `application.yml` files (Tomcat behind FAPI2 proxy; never set both legacy and new keys). |
| (b) | Tomcat `server.tomcat.servlet.use-relative-redirects` default `true` & moved `server.tomcat.servlet.*` | Not used | No | **NO_ADOPTION** | Zero `server.tomcat.use-relative-redirects`, `redirect-context-root`, or `additional-tld-skip-patterns` keys in repo; new default `true` aligns with Tomcat. |
| (c) | SSL bundle `options.ciphers` / `options.enabled-protocols` fail-fast on gRPC, LDAP, OTLP | Not used | No | **NO_ADOPTION** | Zero `spring.ssl.bundle.*` options configured; `observability/otel-collector-config.yaml` is the sidecar collector. |
| (d) | OpenTelemetry semantic conventions (`management.observations.conventions=open-telemetry`) & common OTLP fallback (`management.opentelemetry.otlp.*`) | Collector present (`4318`) | No | **ADOPT** | Set `management.observations.conventions: open-telemetry`, `management.opentelemetry.otlp.endpoint: ${OTEL_EXPORTER_OTLP_ENDPOINT:http://localhost:4318}`, `compression: ${OTEL_EXPORTER_OTLP_COMPRESSION:gzip}` in all 5 service `application.yml` files. |
| (e) | Kafka `spring.kafka.listener.await-async-results-on-stop` | Used (`ai-patterns`, `mediator-layer`) | No | **ADOPT** | Set `spring.kafka.listener.await-async-results-on-stop: true` in `ai-patterns` and `mediator-layer` `application.yml` for graceful retry/DLT shutdown. |
| (f) | `RetryPolicySettings` global timeout | Not used | No | **NO_ADOPTION** | Spring Kafka 4 `@RetryableTopic`/`@BackOff` and Temporal `RetryOptions` already enforce bounded retries; `org.springframework.retry` remains forbidden by CI guard. |
| (g) | `spring-boot-properties-migrator` fail mode (`spring.properties.migrator.fail`) | Migrator in all 5 POMs | No | **ADOPT** | Set `spring.properties.migrator.fail: on-error` in all 5 service `application.yml` files so deprecated/removed keys fail startup fast. |
| (h) | SBOM export via `jarmode=tools sbom` | Not used | No | **NO_ADOPTION** | No CycloneDX SBOM embedded in uber-jars yet; Trivy & `osv-scanner` handle CI vulnerability scanning. |
| (i) | Buildpacks (`paketobuildpacks/ubuntu-resolute-builder`, Ubuntu 26.04, `BP_SPRING_CLOUD_BINDINGS_DISABLED=true`) | Not used | No | **NO_ADOPTION** | OPF does not build Java OCI images with buildpacks (only `frontend-x-bank-souq/Dockerfile` exists). |
| (j) | Remaining 4.2 items (4.0 removals, `(Test)RestTemplate`, Pulsar, AMQP 0.9->`spring-boot-rabbitmq`, embedded LDAP, Redis master/replica db, WebFlux multipart limits, Set/Map order, Janino, Micrometer conventions/ignored-meters/long-task-timer/useGlobalRegistry, mvc pathmatch, Maven `useTestClasspath`->`testClasspath`, `SPRING_APPLICATION_JSON` null/empty) | Not used | No | **NO_ADOPTION** | Verified zero matches across all 6 Maven modules, `.github/`, `infrastructure/`, and `observability/`. |

## Totals
- **Adopted**: `4` (`(a)`, `(d)`, `(e)`, `(g)`)
- **No Adoption**: `6` (`(b)`, `(c)`, `(f)`, `(h)`, `(i)`, `(j)`)
- **Breaking Defaults Affecting PR #87**: `0` (`DOES NOT BLOCK`)
