# OPF-61 (OPF-18.13) Java 25 LTS Service Dockerfiles & Container Hardening Evidence

- **Card**: `OPF-61` (`[OPF-18.13] (Optional) Java service Dockerfiles (pinned latest-LTS JDK digest)`)
- **Parent**: `OPF-18` (Spring Boot 4.2.1 & Java 25 LTS Upgrade)
- **Use Case / Feature**: `UC-OPF-01` / `OPF-FS-PLT-01` / `OPF-F-61`
- **Owner**: Platform Security & DevSecOps Lead
- **Debt Addressed**: `DEBT-OPF-5F0F89BC` (`gate_b:ci_failed`), `DEBT-OPF-11DDF676` (`gate_b:independent_audit_missing`), `DEBT-OPF-138A90D5` (`gate_b:coverage_below_85`)

## 1. Pinned Multi-Arch Java 25 LTS Base Images

All five deployable OPF V4 Java 25 LTS Spring Boot 4.2.1 microservices ship multi-stage Dockerfiles pinned to immutable multi-architecture (`linux/amd64` and `linux/arm64/v8`) SHA-256 digests:

| Stage | Base Image Reference | Purpose |
|---|---|---|
| `builder` | `maven:3.9.16-eclipse-temurin-25-alpine@sha256:781f1da87cd3d142e66e47cc149c4582a652fb7f574648206d1e956170c0dc90` | Compiles and repackages executable Spring Boot 4.2.1 fat JAR with JDK 25 LTS (`--release 25`) |
| `runtime` | `eclipse-temurin:25-jre-alpine@sha256:69c2a26e9894016e274c880fa542956d005b3755f84db765145185e87405bd89` | Minimal JRE 25 LTS Alpine runtime upgraded with `apk upgrade --no-cache`, non-root `USER 10001:10001`, `STOPSIGNAL SIGTERM`, `HEALTHCHECK`, exec-form `ENTRYPOINT ["java", "-jar", "/app/app.jar"]` |

## 2. Service Coverage Inventory

| Microservice | Dockerfile | `.dockerignore` | Default Container Port | Loopback Host Port (`.env.example`) | Executable Entrypoint |
|---|---|---|---|---|---|
| `identity-access/party-data-service` | [Dockerfile](../../identity-access/party-data-service/Dockerfile) | [.dockerignore](../../identity-access/party-data-service/.dockerignore) | `8081` | `127.0.0.1:${PARTY_DATA_HOST_PORT:-18081}` | `PartyDataApplication` |
| `mediator-layer` | [Dockerfile](../../mediator-layer/Dockerfile) | [.dockerignore](../../mediator-layer/.dockerignore) | `8082` | `127.0.0.1:${MEDIATOR_HOST_PORT:-18082}` | `MediatorApplication` |
| `anti-corruption-layer` | [Dockerfile](../../anti-corruption-layer/Dockerfile) | [.dockerignore](../../anti-corruption-layer/.dockerignore) | `8083` | `127.0.0.1:${ACL_HOST_PORT:-18083}` | `AclApplication` |
| `ai-patterns` | [Dockerfile](../../ai-patterns/Dockerfile) | [.dockerignore](../../ai-patterns/.dockerignore) | `8084` | `127.0.0.1:${AI_PATTERNS_HOST_PORT:-18084}` | `AiPatternsApplication` |
| `cognitive-layer` | [Dockerfile](../../cognitive-layer/Dockerfile) | [.dockerignore](../../cognitive-layer/.dockerignore) | `8085` | `127.0.0.1:${COGNITIVE_HOST_PORT:-18085}` | `CognitiveApplication` |

Repository root [.dockerignore](../../.dockerignore), Compose Spec overlay [docker-compose.java-services.yml](../../infrastructure/sandbox/docker-compose.java-services.yml), and [.env.example](../../infrastructure/sandbox/.env.example) enforce consistent context hygiene, bounded memory/CPU caps (`512m` / `0.5` CPU per service, `2.5 GB` total stack ceiling), read-only root filesystems, and env-only configuration.

## 3. Security Scan & Live Container Smoke Evidence

### Trivy Scans (v0.74.0)

- **Dockerfile IaC Misconfiguration (`trivy config --misconfig-scanners dockerfile --severity LOW,MEDIUM,HIGH,CRITICAL --exit-code 1`)**: `0` findings across all 5 Java Dockerfiles (`ai-patterns`, `cognitive-layer`, `mediator-layer`, `anti-corruption-layer`, `identity-access/party-data-service`).
- **Repository Filesystem (`trivy fs --offline-scan --scanners vuln,secret --severity CRITICAL,HIGH --exit-code 1 .`)**: `0` CRITICAL, `0` HIGH, `0` secrets across all 6 Maven POMs and 4 Node lockfiles.
- **Built Runtime Image OS Remediation**:
  - Raw base image `eclipse-temurin:25-jre-alpine@sha256:69c2...` reported `15 HIGH, 0 CRITICAL` fixed Alpine APK CVEs (`busybox`, `openssl`, `ssl_client`).
  - Adding `apk upgrade --no-cache` in the runtime `RUN` layer resolved all 15 CVEs; scanning the built `anti-corruption-layer` runtime image (`trivy image --pkg-types os --scanners vuln,secret --severity CRITICAL,HIGH --exit-code 1`) reported **`0 CRITICAL, 0 HIGH, 0 KEV, 0 secrets`** (Alpine 3.24.4, 44 packages).

### Hardened Live Container Smoke Test (`anti-corruption-layer`)

- **Build Context Size**: `152.69 kB` (verified `.dockerignore` exclusion of `.git`, `target`, `.env`, keys/certs).
- **Image Metadata**: `User=10001:10001`, `StopSignal=SIGTERM`, `Entrypoint=["java","-jar","/app/app.jar"]`, `Size=368,792,799 bytes` (`351.7 MiB`).
- **Container Hardening Flags**: `--read-only --tmpfs /tmp --cap-drop ALL --security-opt no-new-privileges:true --memory 512m --cpus 0.5 -p 127.0.0.1:18083:8083`.
- **Health Probes (HTTP 200)**:
  - `GET http://127.0.0.1:18083/actuator/health/liveness` -> `{"probe":"liveness","service":"anti-corruption-layer","status":"UP"}`
  - `GET http://127.0.0.1:18083/actuator/health/readiness` -> `{"probe":"readiness","service":"anti-corruption-layer","status":"UP"}`
  - `GET http://127.0.0.1:18083/actuator/health` -> `{"service":"anti-corruption-layer","status":"UP"}`
- **Runtime Identity & Footprint**: `uid=10001(appuser) gid=10001(appgroup)`, live `docker stats`: `CPU 1.99%`, `MEM 153.3 MiB / 512 MiB (29.93%)`, `PIDS 22`.
- **Log Secret Hygiene**: `0` secret/credential patterns in container logs.
- **Graceful Shutdown (`SIGTERM`)**: `Tomcat GracefulShutdown` drained cleanly in `10 ms` (`Commencing graceful shutdown` -> `Graceful shutdown complete`, exit code `143`).
- **Compose Spec Validation**: `docker compose -f infrastructure/sandbox/docker-compose.java-services.yml config -q` exited `0`.

## 4. Test, BDD & Coverage Evidence

- **Gherkin Feature**: [opf_61.feature](../../features/backlog/opf_61.feature) (`@OPF-61 @UC-OPF-01 @OPF-FS-PLT-01 @OPF-F-61 @kaneo-backlog @mvp3`, 3 scenarios: `@happy`, `@negative`, `@idempotency`) — RED-first commit before GREEN implementation.
- **Cucumber Runner & Steps**: `Opf61JavaDockerfilesCucumberRunnerTest`, `Opf61JavaDockerfilesStepDefinitions` (real domain verifier assertions, zero stubs).
- **Pure Domain Verifier**: `JavaDockerfilePolicyVerifier` (`99.45%` INSTRUCTION, `98.70%` LINE), `JavaDockerfilePolicyException` (`100.00%`), `JavaDockerfilePolicyReport` (`100.00%`), zero framework imports.
- **Maven JaCoCo Coverage (>= 86% gate)**:
  - `ai-patterns`: `INSTRUCTION=92.03%` (`8926/9699`), `LINE=91.24%` (`1843/2020`).
  - `identity-access/party-data-service`: `INSTRUCTION=91.18%` (`22284/24439`), `LINE=91.82%` (`4422/4816`).
- **Python Validator Coverage (>= 85% gate)**:
  - [validate_java_dockerfiles.py](../../scripts/validate_java_dockerfiles.py): `98.47%` (`129/131` lines covered by [test_validate_java_dockerfiles.py](../../scripts/test_validate_java_dockerfiles.py)).
- **CI Integration**: Wired into `.github/workflows/opf-devsecops-v4.yml` (`architecture-and-docs` job on free self-hosted/ubuntu-latest runners with 40-char SHA-pinned actions).

## 5. Twelve-Factor App Compliance Table

| Factor | Status | Evidence |
|---|---|---|
| I. Codebase | PASS | Single repository (`COPUR/OPF_Agentive_Platform_V4`); identical Dockerfiles and bytecode artifacts across all environments, zero env-branching in application code. |
| II. Dependencies | PASS | Multi-stage Dockerfiles pin both `maven:3.9.16-eclipse-temurin-25-alpine@sha256:781f1da8...` and `eclipse-temurin:25-jre-alpine@sha256:69c2a26e...` by tag + SHA-256 digest; zero `:latest` tags verified by `validate_java_dockerfiles.py` and `JavaDockerfilePolicyVerifier`. |
| III. Config | PASS | All ports, backing service URIs, OTLP endpoints, and shutdown timeouts read exclusively from env placeholders in `application.yml` and `docker-compose.java-services.yml`; template defaults live only in `infrastructure/sandbox/.env.example`; `validate_service_capacity_12factor.py` and `validate_sandbox_secrets.py` PASS. |
| IV. Backing services | PASS | PostgreSQL, MongoDB, Kafka, Temporal, and OTLP collector are attached resources addressed exclusively via env URLs (`MEDIATOR_DB_URL`, `MONGODB_URI`, `SPRING_KAFKA_BOOTSTRAP_SERVERS`, `TEMPORAL_TARGET`, `OTEL_EXPORTER_OTLP_ENDPOINT`). |
| V. Build, release, run | PASS | Strict two-stage build (`builder` compiles via `mvn package`, `runtime` copies only `/app/app.jar`); zero build tools (`mvn`/`gradle`) in runtime stage or `ENTRYPOINT`; verified by `JavaDockerfilePolicyVerifier` (`BUILD_TOOL_IN_ENTRYPOINT`). |
| VI. Processes | PASS | Stateless, share-nothing containers verified live with `--read-only` root filesystem and `--tmpfs /tmp`; zero local-disk persistence. |
| VII. Port binding | PASS | Every service binds `0.0.0.0:${SERVER_PORT}` via Spring Boot embedded Tomcat; `docker-compose.java-services.yml` binds host ports exclusively to loopback (`127.0.0.1:${..._HOST_PORT}:${..._PORT}`) paired with `*_PUBLIC_BASE_URL` in `.env.example`; forwarded-header strategy set to `framework`. |
| VIII. Concurrency | PASS | Each microservice runs as an independent compose service/process with explicit `mem_limit: 512m` and `cpus: 0.5` bounds plus Spring Boot virtual threads and bounded Tomcat/Kafka/Hikari pools. |
| IX. Disposability | PASS | `STOPSIGNAL SIGTERM` + exec-form `ENTRYPOINT ["java", "-jar", "/app/app.jar"]` + `server.shutdown: graceful` (`30s` phase timeout) proven live on `anti-corruption-layer` (`Graceful shutdown complete` in `10 ms` on `docker stop`). |
| X. Dev/prod parity | PASS | Local images use the exact Java 25 LTS JRE, Spring Boot 4.2.1, and production backing engines (PostgreSQL/pgvector, MongoDB 8.0.38 LTS, Kafka KRaft, Temporal) with zero H2/SQLite substitutes. |
| XI. Logs | PASS | Unbuffered structured console logs to stdout/stderr with `%X{traceId:-},%X{spanId:-}` pattern; zero log file handlers enforced by `validate_service_capacity_12factor.py`; live container log secret scan passed (`LOG_SECRET_CHECK_OK`). |
| XII. Admin processes | PASS | One-off administration runs via ephemeral containers from the same immutable image (`docker compose -f infrastructure/sandbox/docker-compose.java-services.yml run --rm ...`); zero admin migration/reset HTTP endpoints. |
