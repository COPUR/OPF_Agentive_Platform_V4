# OPF-42 Frontend, MCP, and CI Script Coverage Gate

## Scope
Enforces mandatory unit/component test suites and >= 85% coverage thresholds across all `frontend-and-mcp` workspaces and Python CI gate scripts in `.github/workflows/opf-devsecops-v4.yml`:

- `opf-nebras-mcp-server`: `npm run test:coverage` compiles `src/` and `tests/server.test.ts` via `tsconfig.test.json` and runs Node test runner coverage (`--test-coverage-lines=85 --test-coverage-functions=85`) over `InMemoryTransport` MCP tool listing, consent generation, salary batch, car lease, and error handling.
- `presentation-layer/developer-portal`: `npm run test:coverage` verifies chat message parsing, WebSocket connection/cleanup, handler dispatch, and SSR rendering of `DeveloperPortal` / `ChatWidget` with >= 85% line and function coverage.
- `presentation-layer/internal-hitl-dashboard`: `npm run test:coverage` verifies WebSocket status/response/error frames, role formatting, scroll/send handlers, and SSR rendering of `HITLDashboard`, `AgentSidebar`, and `HitlChatPanel` with >= 85% line and function coverage.
- `scripts/check_python_coverage.py`: stdlib `trace` + `ast` line-coverage gate verifying >= 85% executable line coverage across Python CI scripts (`scripts/verify_change_evidence.py`, `scripts/test_portal_lockfile_sync.py`, `scripts/test_compose_mongodb_lts.py`).
- `.github/workflows/opf-devsecops-v4.yml`: removes `--if-present` from `npm run test:coverage` in `frontend-and-mcp` and runs `scripts/check_python_coverage.py --min-pct 85` in `architecture-and-docs`.
