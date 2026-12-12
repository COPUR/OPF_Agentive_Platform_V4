# OPF-22: Inter-Module Dependency Boundaries & Hexagonal Architecture Audit

## 1. Allowed Inter-Module Dependency Matrix
All 6 Java Maven modules in `OPF_Agentive_Platform_V4` are independently deployable bounded-context artifacts with **zero allowed Maven or Java source-level cross-module dependencies**:

| Module | Base Package | Allowed Cross-Module Deps | Observed Cross-Module Violations |
|---|---|---|---|
| `ai-patterns` | `com.xbank.opf.patterns` | None (`()` / event/HTTP only) | `0` |
| `cognitive-layer` | `com.xbank.opf.cognitive` | None (`()` / Temporal & REST only) | `0` |
| `mediator-layer` | `com.xbank.opf.mediator` | None (`()` / Kafka outbox only) | `0` |
| `anti-corruption-layer` | `com.xbank.opf.acl` | None (`()` / REST ACL only) | `0` |
| `identity-access/party-data-service` | `com.xbank.opf.party` | None (`()` / OAuth2 & Mongo only) | `0` |
| `opf-nebras-java-sdk` | `com.xbank.opf.sdk` | None (`()` / client SDK only) | `0` |

## 2. CI-Blocking Enforcement (`scripts/validate_module_boundaries.py`)
- Executed automatically in `.github/workflows/opf-devsecops-v4.yml` (`architecture-and-docs` job) with `>= 85%` Python unit test coverage (`scripts/test_validate_module_boundaries.py`).
- Fails the build immediately (`exit 1`) on any unapproved POM dependency between internal modules, any cross-module `com.xbank.opf.*` Java import, or any **new** hexagonal layer leak (`domain -> adapter/infrastructure/application/framework` or `application -> adapter/infrastructure`).

## 3. Existing Baseline Hexagonal Boundary Violations Inventory (Ratchet-Locked)
Static audit on `origin/master` found `0` inter-module leaks and `9` pre-existing intra-module hexagonal leaks (locked in `BASELINE_HEXAGONAL_EXCEPTIONS` so they cannot expand while slated for cleanup):

1. `cognitive-layer/src/main/java/com/xbank/opf/cognitive/application/HarnessOrchestrator.java` -> imports `com.xbank.opf.cognitive.adapter.out.llm.LlmClient` (`application -> adapter.out`).
2. `anti-corruption-layer/src/main/java/com/xbank/opf/acl/application/service/ProviderAccountQueryService.java` -> imports `com.xbank.opf.acl.infrastructure.config.AclResilienceProperties` (`application -> infrastructure.config`).
3. `anti-corruption-layer/src/main/java/com/xbank/opf/acl/domain/model/AclEvidenceEvent.java` -> imports `com.xbank.opf.acl.application.port.in.ProviderAccountQueryCommand` (`domain -> application`).
4. `anti-corruption-layer/src/main/java/com/xbank/opf/acl/domain/model/AclEvidenceEvent.java` -> imports `com.xbank.opf.acl.application.port.in.ProviderPaymentCommand` (`domain -> application`).
5. `anti-corruption-layer/src/main/java/com/xbank/opf/acl/domain/port/out/BaaSProviderAccountPort.java` -> imports `com.xbank.opf.acl.application.port.in.ProviderAccountQueryCommand` (`domain -> application`).
6. `anti-corruption-layer/src/main/java/com/xbank/opf/acl/domain/port/out/BaaSProviderPaymentPort.java` -> imports `com.xbank.opf.acl.application.port.in.ProviderPaymentCommand` (`domain -> application`).
7. `anti-corruption-layer/src/main/java/com/xbank/opf/acl/domain/port/out/BaaSProviderEntitlementPort.java` -> imports `com.xbank.opf.acl.application.port.in.ProviderEntitlementCommand` (`domain -> application`).
8. `anti-corruption-layer/src/main/java/com/xbank/opf/acl/domain/port/out/BaaSProviderLoanPort.java` -> imports `com.xbank.opf.acl.application.port.in.ProviderLoanCommand` (`domain -> application`).
9. `anti-corruption-layer/src/main/java/com/xbank/opf/acl/domain/port/out/BaaSProviderRiskPort.java` -> imports `com.xbank.opf.acl.application.port.in.ProviderRiskCommand` (`domain -> application`).
