# OPF-11 (OPF4-T07): DR/BCP Runbooks & Per-Microservice JVM Sizing / Thread / GC Guidance

## 1. Recovery Objectives (RTO / RPO) & DR/BCP Runbooks
| Tier / Dependency | RTO | RPO | Recovery & Backup Verification Procedure |
|---|---|---|---|
| Core Open Finance APIs (`party-data-service`, `mediator-layer`, `anti-corruption-layer`) | <= 5 min | 0 (multi-AZ synchronous DB + Kafka RF=3) | PodDisruptionBudget `minAvailable: 1` + HPA `minReplicas: 2`; drain failing AZ, verify `/actuator/health/readiness` and FAPI2 JWK sync. |
| MongoDB (`party-data-service` consent/TPP ledger) | <= 15 min | <= 1 min | Point-in-time oplog restore + verify unique consent/client indexes before opening Kong ingress. |
| PostgreSQL + `pgvector` (`semantic_cache` + Temporal persistence) | <= 15 min | <= 5 min | Restore basebackup + WAL replay; rebuild IVFFlat/HNSW semantic index before clearing cache warm-up flag. |
| Kafka 4.3.2 KRaft & Temporal (`ai-patterns`, `mediator-layer`) | <= 10 min | <= 1 min | Multi-AZ KRaft quorum (3 controllers, 3 brokers, `min.insync.replicas=2`); replay `.dlt` records only after HITL root-cause clearance. |

## 2. JVM Sizing, Virtual Threads & GC Guidance (Java 21/26 Containers)
| Service | Container Limits (CPU / Mem) | JVM Heap & GC Flags | Concurrency / Thread Bounds |
|---|---|---|---|
| `party-data-service` | `1000m` / `1024Mi` | `-XX:+UseZGC -XX:+ZGenerational -XX:InitialRAMPercentage=50.0 -XX:MaxRAMPercentage=75.0 -XX:+ExitOnOutOfMemoryError` | Virtual threads enabled (`spring.threads.virtual.enabled=true`), Mongo pool `maxSize=40`, RestClient read timeout `5s`. |
| `mediator-layer` | `1000m` / `1024Mi` | `-XX:+UseZGC -XX:+ZGenerational -XX:InitialRAMPercentage=50.0 -XX:MaxRAMPercentage=75.0 -XX:+ExitOnOutOfMemoryError` | Outbox poller bulkhead max `8` concurrent workers, Temporal gRPC stub deadline `10s`. |
| `anti-corruption-layer` | `1000m` / `1024Mi` | `-XX:+UseG1GC -XX:MaxGCPauseMillis=100 -XX:MaxRAMPercentage=75.0 -XX:+ExitOnOutOfMemoryError` | BaaS provider circuit breaker (`failureRateThreshold=50%`, wait `30s`), bulkhead max `32` calls. |
| `ai-patterns` | `1500m` / `1536Mi` | `-XX:+UseZGC -XX:+ZGenerational -XX:InitialRAMPercentage=45.0 -XX:MaxRAMPercentage=70.0 -XX:+ExitOnOutOfMemoryError` | Bounded Kafka consumer concurrency `3` partitions, Temporal activity max concurrent executions `10`, isolated from core OPF AISP pods via `NetworkPolicy` + separate HPA. |
| `cognitive-layer` | `1000m` / `1024Mi` | `-XX:+UseZGC -XX:+ZGenerational -XX:MaxRAMPercentage=70.0 -XX:+ExitOnOutOfMemoryError` | Temporal workflow cache `maxWorkflowThreadCount=200`. |

## 3. Kubernetes Resilience Controls Verified in CI
- Manifest: `infrastructure/openshift/06-pdb-hpa-netpol.yaml` defines `PodDisruptionBudget` (`minAvailable >= 1`), `HorizontalPodAutoscaler` (`minReplicas >= 2`), `default-deny-all`, and service-scoped `NetworkPolicy` ingress/egress controls.
- CI check: `scripts/validate_k8s_resilience.py` validates resource counts and runbook sections under `scripts/check_python_coverage.py --min-pct 85`.
