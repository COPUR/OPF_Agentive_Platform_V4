# OPF-17 (OPF4-T12): Formal STRIDE Threat Model & Per-Module JaCoCo Gate Matrix

## 1. System Trust Boundaries
1. **TB-1 Edge Ingress -> Kong AI/FAPI2 Gateway:** Untrusted external TPP/customer traffic enters over TLS; mTLS (`PeerAuthentication: STRICT`), FAPI2 DPoP/PKCE/JARM, `X-FAPI-Interaction-ID`, and per-credential rate limits isolate downstream core APIs.
2. **TB-2 Kong Gateway -> Party Data & Cognitive Services:** Stateless JWT issuer/audience verification + `CognitiveIdentitySeparationFilter` + `AclIdentitySeparationFilter` strictly partition `TPP`, `CUSTOMER`, `INTERNAL_OPERATOR`, `LFI`, and `AGENT_FTE`.
3. **TB-3 Cognitive Harness -> LLM Providers, `pgvector` Semantic Cache & MCP Tools:** Prompt injection, PII leaks, and unsafe side-effect writes are blocked deterministically by `StructuredOpenFinanceSanitizer`, `PiiTokenVault`, `ProbabilisticToDeterministicSandwich`, `SemanticCacheGate`, `McpToolExecutionAdmissionGate`, and `MemoryWriteAdmissionGate`.
4. **TB-4 Mediator Outbox -> Kafka Events & Temporal Sagas -> BaaS ACL:** Transactional outbox, idempotency keys, `@RetryableTopic(autoCreateTopics="false")` + manual `Acknowledgment` + SHA-256 `@DltHandler`, and Temporal `Saga` compensations protect financial consistency.
5. **TB-5 CI/CD & Cluster Deployment:** `gitleaks`, `cvedetector-scan` (CRIT=0/KEV=0), `default-deny-all` NetworkPolicies, PDBs/HPAs, and CAB/ARB checksummed evidence packs gate promotion.

## 2. STRIDE Threat Catalog & Verified Controls
| STRIDE Category | Concrete Threat Scenario | Preventative Control & Module | Verification Evidence |
|---|---|---|---|
| **Spoofing** | Replayed or stolen bearer/DPoP token impersonates LFI or internal Agent-FTE | `DpopProofValidator`, `MtlsCertificateBindingValidator`, `AclIdentitySeparationFilter`, `CognitiveIdentitySeparationFilter` | `CaapFapi2ExecutableComplianceCiTest`, `AclIdentitySeparationFilterTest` |
| **Tampering** | Prompt injection or modified JSON schema tricks MCP tool / memory bank write; SQL injection into `pgvector` cache | `McpToolExecutionAdmissionGate`, `MemoryWriteAdmissionGate`, `PgVectorSemanticCacheStore` `PreparedStatement` + `toVectorLiteral` | `McpAndMemoryAdmissionTest`, `PgVectorCacheTokenAndMcpContractTest`, `tests/mcp-contract.test.ts` |
| **Repudiation** | Unaudited HITL decision or missing distributed trace/correlation across Kafka & Jira/Confluence | `W3cTraceContext`, `ApiSunsetAndDeprecationFilter`, `AclAuditPort`, `WebClientJiraHitlLedgerAdapter` / `WebClientConfluenceEvidenceAdapter` | `OtelSloAndLogRedactionTest`, `BaaSLoanEntitlementRiskSlicesTest`, `JiraSlackConfluenceAdaptersTest` |
| **Information Disclosure** | Raw IBAN/EID/PAN/Bearer leaks via LLM prompts, cross-partition cache hit, logs, or stacktraces | `StructuredOpenFinanceSanitizer`, `PiiTokenVault`, `PgVectorSemanticCacheStore` partition scoping, `RedactingMessageConverter`, `RedactingThrowableConverter` | `AiSecurityRegressionCorpusTest`, `OtelSloAndLogRedactionTest`, `generate_cab_arb_pack.py` |
| **Denial of Service** | Unbounded LLM token spend, poison-pill Kafka partition crash-loop, or voluntary pod eviction outage | `FteCostOptimizer` per-role `ReentrantLock`, `@RetryableTopic` poison exclusion + `.dlt`, `06-pdb-hpa-netpol.yaml` PDBs/HPAs | `FteCostOptimizerConcurrencyTest`, `KafkaAndTemporalResilienceTest`, `validate_k8s_resilience.py` |
| **Elevation of Privilege** | External TPP/customer invoking `/internal/acl/v4/**` or unauthorized agent triggering Jira/Slack/Confluence | `AclIdentitySeparationFilter`, `AgentIdentityProfile.hasRole(...)` RBAC guards, `default-deny-all` NetworkPolicy | `AclIdentitySeparationFilterTest`, `WebClientJiraAdapterTest`, `JiraSlackConfluenceAdaptersTest` |

## 3. Enforced Per-Module JaCoCo `0.8.15` Quality Gates
| Module | `coverage.minimum` | Enforced Goal | Verified Gate |
|---|---|---|---|
| `ai-patterns` | `0.86` (Line + Instruction) | `jacoco:check` | `ai-patterns/pom.xml` |
| `identity-access/party-data-service` | `0.86` (Line + Instruction) | `jacoco:check` | `identity-access/party-data-service/pom.xml` |
| `mediator-layer` | `0.86` (Instruction, measured 98%+) | `jacoco:check` | `mediator-layer/pom.xml` |
| `cognitive-layer` | `0.86` (Instruction) | `jacoco:check` | `cognitive-layer/pom.xml` |
| `anti-corruption-layer` | `0.86` (Instruction) | `jacoco:check` | `anti-corruption-layer/pom.xml` |
| `opf-nebras-java-sdk` | `0.86` (Instruction) | `jacoco:check` | `opf-nebras-java-sdk/pom.xml` |
