# OPF_Agentive_Platform_V4 Refactor Changelog

## 2026-07-02

### Implemented

- Added a root Maven aggregator `pom.xml` so Java modules can be tested from the repository root.
- Introduced the first cognitive-layer hexagonal boundary for account access:
  - `FetchAccountsUseCase` input port.
  - `OpenFinanceWorkflowPort` output port.
  - `FetchAccountsService` application service.
  - Temporal and local adapters for account workflow access.
- Updated `OpenFinanceController` to depend on `FetchAccountsUseCase` instead of constructing `WorkflowClient` directly.
- Split account fetching into `AccountAccessWorkflow`, removing the previous query-on-unstarted-workflow path from `OpenFinanceWorkflow`.
- Added local-profile AI adapters:
  - `LocalLlmClient` for `cognitive-layer`.
  - `LocalAiModelClient` for `ai-patterns`.
- Fixed Vite TypeScript build blockers by removing unused React default imports from the Souq portal components.
- Added focused tests for the new cognitive account-fetching use case and Temporal adapter.

### Refactor Intent

- Start implementing the Java hexagonal architecture guardrails without performing a risky full package migration in one pass.
- Keep Spring MVC controllers at the edge and move orchestration decisions behind use-case and output-port interfaces.
- Make the local developer path more deterministic with mock AI adapters.

### Verification Results

- `mvn test` at repository root passed across all six Java modules.
- `mvn test` in `cognitive-layer` passed with 15 tests.
- `mvn test` in `ai-patterns` passed with 27 tests.
- `npm run build` in `frontend-x-bank-souq` passed.

### Known Follow-Ups

- JaCoCo was upgraded to 0.8.15 for coverage-gated Java slices to support the local Java 26 runtime and enforce the 86% instruction coverage gate.
- Root Maven aggregation is present, but dependency and plugin versions still need central management.
- Temporal worker registration remains incomplete for a full Spring runtime.

## 2026-07-04

### Implemented

- Created a separate leading-technology HLD deck:
  - `outputs/opf_agentive_platform_v4_leading_technology_hld_revision.pptx`
  - `outputs/opf_agentive_platform_v4_leading_technology_hld_revision_script.md`
- Extended the prior technology HLD narrative with five additional slides covering:
  - AI analogy briefing using an industrial-control-system framing.
  - Industrial effects of the OPF platform as a bank-grade API product factory.
  - Codex enablement map for AGENTS.md, skills, MCP, hooks, permissions, subagents, and governance APIs.
  - Codex ROI model based on time saved, rework avoided, evidence reuse, and platform leverage.
  - ROI instrumentation through Codex analytics, engineering flow, contract quality, evidence reuse, and operational risk metrics.
- Tightened long slide titles to keep the deck presentation-friendly and technology oriented.

### Refactor Intent

- Position the project for a Lead / Principal Architect discussion where the audience expects both HLD depth and executive technology value.
- Make Codex usage credible by separating delivery enablement from production banking authority.
- Avoid unsupported ROI claims by presenting formulas, telemetry sources, and measurement gates instead of invented percentages.

### Verification Results

- Regenerated the PowerPoint deck with `@oai/artifact-tool`.
- Rendered the deck to PNG previews and inspected the slide contact sheet.
- Ran the presentation overflow check successfully: `Test passed. No overflow detected.`

### Known Follow-Ups

- Replace illustrative ROI variables with measured project baselines once Codex analytics, git/CI metrics, gateway telemetry, Dynatrace/OTel, and delivery timesheets are available.
- Keep the leading-technology deck synchronized with future ADR decisions for gateway control plane, identity split, data-tier sequencing, AI guardrails, and deployment topology.
