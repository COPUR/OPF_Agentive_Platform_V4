# OPF-11 (OPF4-T07): DR/BCP Runbooks & Per-Microservice JVM Sizing / Thread / GC Guidance

## 1. Recovery Objectives (RTO / RPO) & DR/BCP Runbooks
| Tier / Dependency | RTO | RPO | Recovery & Backup Verification Procedure |
|---|---|---|---|
| Edge Ingress (`kong-gateway`) | <= 3 min | 0 (declarative GitOps) | Re-apply declarative `kong.yml`, validate `mtls-auth` + FAPI2 correlation plugins, and drain unhealthy AZ pods via `kong-gateway-pdb`. |
| Core Open Finance APIs (`party-data-service`, `mediator-layer`, `cognitive-layer`, `anti-corruption-layer`) | <= 5 min | 0 (multi-AZ synchronous DB + Kafka RF=3) | PodDisruptionBudget `minAvailable: 1` + HPA `minReplicas: 2`; drain failing AZ, verify `/actuator/health/readiness` and FAPI2 JWK sync. |
| MongoDB (`party-data-service` consent/TPP ledger) | <= 15 min | <= 1 min | Point-in-time oplog restore + verify unique consent/client indexes before opening Kong ingress. |
| PostgreSQL + `pgvector` (`semantic_cache` + Temporal persistence) | <= 15 min | <= 5 min | Restore basebackup + WAL replay (`pg_restore`/PITR); rebuild IVFFlat/HNSW semantic index before clearing cache warm-up flag. |
| Kafka 4.3.2 KRaft & Temporal (`ai-patterns`, `mediator-layer`) | <= 10 min | <= 1 min | Production multi-AZ KRaft quorum (3 controllers, 3 brokers, `min.insync.replicas=2`; note sandbox uses single-broker `03-temporal-kafka.yaml`); replay `.dlt` records only after HITL root-cause clearance. |

### Multi-AZ Failover & Restore Verification Steps
1. Cordon and drain impaired zone nodes respecting PDBs (`minAvailable: 1`); confirm HPA keeps >= 2 replicas ready per service.
2. Restore PostgreSQL PITR / MongoDB oplog before reopening `kong-gateway` ingress; run synthetic FAPI2 consent/account read check.
3. For `.dlt` replay, verify dead-letter digest root cause in Temporal UI / audit log and re-drive only after schema validation passes.

## 2. Runtime Sizing, Virtual Threads & GC Guidance (Java 25 LTS Default Runtime & Kong)
> **Note on GC Flags:** CI and target Java 25 LTS containers remove `-XX:+ZGenerational` because Generational ZGC is default under `-XX:+UseZGC` (JDK 21 LTS containers must add `-XX:+ZGenerational` explicitly). Every JVM container must configure heap dump capture on OOM.

| Service | Container Limits (CPU / Mem) | JVM / Runtime Flags | Concurrency / Thread Bounds |
|---|---|---|---|
| `party-data-service` | `1000m` / `1024Mi` | `-XX:+UseZGC -XX:InitialRAMPercentage=50.0 -XX:MaxRAMPercentage=75.0 -XX:+HeapDumpOnOutOfMemoryError -XX:HeapDumpPath=/var/log/heapdump.hprof -XX:+ExitOnOutOfMemoryError` | Virtual threads enabled (`spring.threads.virtual.enabled=true`), Mongo pool `maxSize=40`, RestClient read timeout `5s`. |
| `mediator-layer` | `1000m` / `1024Mi` | `-XX:+UseZGC -XX:InitialRAMPercentage=50.0 -XX:MaxRAMPercentage=75.0 -XX:+HeapDumpOnOutOfMemoryError -XX:HeapDumpPath=/var/log/heapdump.hprof -XX:+ExitOnOutOfMemoryError` | Outbox poller bulkhead max `8` concurrent workers, Temporal gRPC stub deadline `10s`. |
| `anti-corruption-layer` | `1000m` / `1024Mi` | `-XX:+UseG1GC -XX:MaxGCPauseMillis=100 -XX:InitialRAMPercentage=50.0 -XX:MaxRAMPercentage=75.0 -XX:+HeapDumpOnOutOfMemoryError -XX:HeapDumpPath=/var/log/heapdump.hprof -XX:+ExitOnOutOfMemoryError` | BaaS provider circuit breaker (`failureRateThreshold=50%`, wait `30s`), bulkhead max `32` calls. |
| `ai-patterns` | `1500m` / `1536Mi` | `-XX:+UseZGC -XX:InitialRAMPercentage=45.0 -XX:MaxRAMPercentage=70.0 -XX:+HeapDumpOnOutOfMemoryError -XX:HeapDumpPath=/var/log/heapdump.hprof -XX:+ExitOnOutOfMemoryError` | Bounded Kafka consumer concurrency `3` partitions, Temporal activity max concurrent executions `10`, isolated from core OPF AISP pods via `NetworkPolicy` + separate HPA. |
| `cognitive-layer` | `1000m` / `1024Mi` | `-XX:+UseZGC -XX:InitialRAMPercentage=50.0 -XX:MaxRAMPercentage=70.0 -XX:+HeapDumpOnOutOfMemoryError -XX:HeapDumpPath=/var/log/heapdump.hprof -XX:+ExitOnOutOfMemoryError` | Temporal workflow cache `maxWorkflowThreadCount=200`. |
| `kong-gateway` | `500m` / `512Mi` | `KONG_NGINX_WORKER_PROCESSES=auto`, `KONG_MEM_CACHE_SIZE=128m` | Envoy/Kong connection pool keepalive `60s`, upstream timeout `5s`, rate-limiting per credential. |

## 3. Kubernetes Resilience Controls Verified in CI
- Manifest: `infrastructure/openshift/06-pdb-hpa-netpol.yaml` defines `PodDisruptionBudget` (`minAvailable >= 1`), `HorizontalPodAutoscaler` (`minReplicas >= 2` with scaleUp/scaleDown `behavior` stabilization windows), `default-deny-all`, `allow-dns-egress`, `backing-services-netpol`, and service-scoped `NetworkPolicy` ingress/egress controls for all 6 platform workloads (`party-data-service`, `mediator-layer`, `cognitive-layer`, `anti-corruption-layer`, `ai-patterns`, `kong-gateway`).
- CI check: `scripts/validate_k8s_resilience.py` validates resource invariants, NetworkPolicy hygiene (`default-deny-all`, DNS egress, no `0.0.0.0/0` `ipBlock`), and runbook sections under `scripts/check_python_coverage.py --min-pct 85`.
