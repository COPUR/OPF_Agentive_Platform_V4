# OPF-17 (OPF4-T12): Formal STRIDE Threat Model & Per-Module JaCoCo Gate Matrix

## 1. System Trust Boundaries
1. **TB-1 Edge Ingress -> Istio/Kong Gateway:** External TPP and customer traffic crosses TLS/mTLS edge policies (`infrastructure/openshift/04-istio-routing.yaml`, `infrastructure/openshift/05-mtls-mesh-policy.yaml`) enforcing `PeerAuthentication` (`STRICT`), DPoP proof validation, and mTLS certificate binding before reaching internal services.
2. **TB-2 Gateway -> Party Data & Cognitive Services:** Stateless JWT issuer/audience verification (Istio RequestAuthentication and AuthorizationPolicy in `infrastructure/openshift/05-mtls-mesh-policy.yaml`), `JwtClaimAuthorizationManager`, `CognitiveIdentitySeparationFilter`, and `FteIdentitySeparationFilter` strictly partition `TPP`, `CUSTOMER`, `INTERNAL_OPERATOR`, `LFI`, and `AGENT_FTE`.
3. **TB-3 Cognitive Harness -> LLM Clients, Semantic Cache & External Adapters:** Prompt injection, PII exposure, and unvalidated probabilistic actions are bounded deterministically by `StructuredOpenFinanceSanitizer`, `AiDataSanitizer`, `PiiTokenVault`, `ProbabilisticToDeterministicSandwich`, `SemanticCacheGate`, and RBAC-guarded `WebClientJiraAdapter` / `WebClientGithubAdapter`.
4. **TB-4 Mediator Outbox -> Kafka Workflows -> BaaS ACL:** `MediatorIdentityPolicy`, `PaymentCommandService`, `AclIdentitySeparationFilter`, `AclAuditPort`, and `AclTraceContext` enforce idempotent command persistence, structured audit logging, and strict internal-only `/internal/acl/v4/**` access.
5. **TB-5 CI/CD & Quality Gates:** `.github/workflows/opf-devsecops-v4.yml` runs `mvn` `verify` (`jacoco:check` `>= 0.86` across all 6 Maven modules), `scripts/validate_threat_model.py`, `scripts/verify_change_evidence.py`, secret scanning, and Trivy filesystem/IaC scanning (`CRITICAL,HIGH`).

## 2. STRIDE Threat Catalog & Verified Controls
| STRIDE Category | Concrete Threat Scenario | Preventative Control & Module | Verification Evidence |
|---|---|---|---|
| **Spoofing** | Replayed or stolen bearer/DPoP token impersonates TPP, LFI, or internal Agent-FTE | `DpopProofValidator`, `MtlsCertificateBindingValidator`, `ApiSecurityConfig`, `AclIdentitySeparationFilter`, `CognitiveIdentitySeparationFilter`, `FteIdentitySeparationFilter` | `CaapFapi2ExecutableComplianceCiTest`, `DpopProofValidatorTest`, `MtlsCertificateBindingValidatorTest`, `AclIdentitySeparationFilterTest`, `CognitiveIdentitySeparationFilterTest`, `FteIdentitySeparationFilterTest` |
| **Tampering** | Prompt injection or manipulated payload alters deterministic routing, cache scope, or payment outbox state | `ProbabilisticToDeterministicSandwich`, `SemanticCacheGate`, `InMemorySemanticCacheStore`, `PrivacyScope`, `MediatorIdentityPolicy`, `PaymentCommandService` | `ProbabilisticToDeterministicSandwichTest`, `SemanticCacheGateTest`, `ModelAgnosticHarnessSemanticCacheTest`, `MediatorOutboxTest`, `MediatorIdentityPolicyTest`, `opf-nebras-mcp-server/tests/server.test.ts` |
| **Repudiation** | Unaudited BaaS query, deprecated API invocation, or untraced external ticket/PR action | `AclTraceContext`, `AclAuditPort`, `StructuredAclAuditAdapter`, `ApiSunsetAndDeprecationFilter`, `WebClientJiraAdapter`, `WebClientGithubAdapter` | `ProviderAccountQueryServiceTest`, `ProviderPaymentServiceTest`, `ApiSunsetAndDeprecationFilterTest`, `WebClientJiraAdapterTest`, `WebClientGithubAdapterTest` |
| **Information Disclosure** | Raw IBAN/EID/PAN or secrets leak via prompts, logs, tokens, or shared semantic cache | `StructuredOpenFinanceSanitizer`, `AiDataSanitizer`, `PiiTokenVault`, `PromptOptimizationPolicy`, `SemanticCacheGate`, `ApiTokenizationService` | `AiSecurityRegressionCorpusTest`, `DataSanitizerTest`, `PromptOptimizationPolicyTest`, `SemanticCacheGateTest`, `ApiTokenizationServiceTest` |
| **Denial of Service** | Concurrent Agent-FTE token spend races, upstream LLM outages, or malformed Kafka events stall processing | `FteCostOptimizer`, `CognitiveCircuitBreaker`, `AgentFteKafkaListener`, `AgentIngestionKafkaListener`, `AgentWorkflowOrchestrator` | `FteCostOptimizerConcurrencyTest`, `FteCostOptimizerTest`, `CognitiveCircuitBreakerTest`, `AgentFteKafkaListenerAndControllerTest`, `AgentIngestionKafkaListenerTest` |
| **Elevation of Privilege** | External TPP/customer invokes internal ACL/scrum approval routes or bypasses mesh/CI gates | `JwtClaimAuthorizationManager`, `AclIdentitySeparationFilter`, `CognitiveIdentitySeparationFilter`, `FteIdentitySeparationFilter`, `AgentIdentityProfile`, `infrastructure/openshift/05-mtls-mesh-policy.yaml` | `JwtClaimAuthorizationManagerTest`, `AclIdentitySeparationFilterTest`, `CognitiveIdentitySeparationFilterTest`, `FteIdentitySeparationFilterTest`, `AgentIdentityProfileTest`, `scripts/verify_change_evidence.py`, `scripts/validate_threat_model.py` |

## 3. Enforced Per-Module JaCoCo `0.8.15` Quality Gates
| Module | `coverage.minimum` | Enforced Goal | Verified Gate |
|---|---|---|---|
| `ai-patterns` | `0.86` (Line + Instruction) | `jacoco:check` | `ai-patterns/pom.xml` |
| `identity-access/party-data-service` | `0.86` (Line + Instruction) | `jacoco:check` | `identity-access/party-data-service/pom.xml` |
| `mediator-layer` | `0.86` (Instruction) | `jacoco:check` | `mediator-layer/pom.xml` |
| `cognitive-layer` | `0.86` (Instruction) | `jacoco:check` | `cognitive-layer/pom.xml` |
| `anti-corruption-layer` | `0.86` (Instruction) | `jacoco:check` | `anti-corruption-layer/pom.xml` |
| `opf-nebras-java-sdk` | `0.86` (Instruction) | `jacoco:check` | `opf-nebras-java-sdk/pom.xml` |
