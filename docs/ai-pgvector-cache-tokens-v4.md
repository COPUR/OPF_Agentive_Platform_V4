# OPF-13 (OPF4-T09): PgVector Semantic Cache, Real Model Token Capture & MCP Contract Tests

## Changes
- `PgVectorSemanticCacheStore` (`SemanticCacheStorePort`):
  - Implements JDBC/PostgreSQL `pgvector` persistence & partition-scoped cosine similarity lookup (`route = ? AND privacy_scope = ? AND privacy_partition = ? AND expires_at > CURRENT_TIMESTAMP`, ordered by `embedding <=> CAST(? AS vector) ASC LIMIT 1`).
  - Uses parameterized `PreparedStatement` bindings, finite-number & dimension validation (`dimensions=64`), idempotent `ON CONFLICT (key_hash) DO UPDATE` upsert, and `@ConditionalOnBean(DataSource.class)` `@Primary` activation while keeping `InMemorySemanticCacheStore` as fallback when no `DataSource` is bound.
- `ModelTokenUsage`, `AiMessage`, `LocalAiModelClient`, `ModelAgnosticHarness`, `FteEconomicsProfile`, `FteCostOptimizer`, `FteHarnessCoordinator`:
  - Captures provider-reported `ModelTokenUsage(promptTokens, completionTokens, totalTokens, source)` (or deterministic measured token counts when an adapter omits usage metadata), tracks per-session cumulative token usage without incrementing model tokens on semantic cache hits, and persists observed prompt/completion token totals onto `FteEconomicsProfile`.
- `opf-nebras-mcp-server` (`src/index.ts`, `tests/mcp-contract.test.ts`):
  - Enforces fail-closed runtime validation matching `NEBRAS_TOOLS` JSON Schemas across `nebras_initiate_consent`, `nebras_execute_salary_batch`, and `nebras_execute_car_lease` (`npm run test:coverage` verified >= 85% lines & functions).
