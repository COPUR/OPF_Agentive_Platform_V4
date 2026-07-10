# OPF_Agentive_Platform_V4 Delivery Standard

This standard keeps implementation, tests, and documentation moving together. It applies to every repository change unless the change is explicitly documentation-only.

## Non-Negotiable Rules

1. **TDD first for behavior changes**
   - Start with a failing unit, contract, integration, or UI test that describes the expected behavior.
   - Implement the smallest production change that makes the test pass.
   - Refactor only after the test is green.
   - Keep the test close to the touched boundary: domain tests for rules, application tests for orchestration, adapter tests for REST/persistence/security mapping.

2. **Documentation changes travel with code changes**
   - Update the document that would mislead the next engineer if left stale.
   - For API behavior, update the OpenAPI contract.
   - For architecture or risk posture, update the HLD, LLD, ARB/CAB docs, or gap backlog.
   - For delivery process changes, update this standard and the README index.

3. **Evidence must be visible**
   - A pull request that changes production source must include test evidence and documentation evidence.
   - The PR description must name the tests run and the documents updated.
   - If no documentation change is needed, record the reason in the PR description and add a reviewer-visible note.

4. **Coverage gates are executable, not aspirational**
   - New Java behavior must include focused tests at the touched boundary.
   - Modules with a JaCoCo gate must keep instruction coverage at or above 86%.
   - Current enforced modules are `cognitive-layer`, `anti-corruption-layer`, and `opf-nebras-java-sdk`; remaining modules must not claim the 86% gate until their POMs enforce it and their tests pass.

## Documentation Update Matrix

| Change Type | Required Documentation Evidence |
|---|---|
| REST/API request, response, status, error, auth, or URL behavior | `docs/api/opf-agentive-platform-v4-api-contract-v0.1.0-openapi-3.1.yaml` and, when narrative changes, `docs/api_and_ai_anatomy_v4.md` |
| Domain workflow, state machine, consent, TPP admission, or security decision | `docs/gap_todo_v4.md`, relevant HLD/LLD section, and ARB/CAB docs when risk posture changes |
| Architecture boundary, port/adapter shape, dependency direction, or module responsibility | `docs/lld_document_v4.md`, `docs/system_architecture_v4.md`, or `docs/refactor_gap_report.md` |
| ACL provider mapping, silver-copy fallback, provider exception taxonomy, or BaaS provider integration behavior | `docs/baas_provider_integration_system_design_v4.md`, `docs/baas_provider_integration_lld_v4.md`, `docs/lld_document_v4.md`, and relevant ACL/DDD diagrams |
| Deployment, infrastructure, secrets, resilience, or DR/BCP behavior | `docs/deployment_plan_v4.md`, `docs/technology_architecture_v4.md`, and CAB docs when operational risk changes |
| AI, agent, model, memory, MCP, or prompt/data-safety behavior | Both AI-native bibles must be checked: `docs/ai-native-pillars.md` for strategic principle fit and `docs/ai-native.md` for runtime communication fit. Update `docs/agent-native-arch.md` or `docs/nebras_mcp_integration_v4.md` when their requirements or MCP implementation guidance changes. |
| Probabilistic-to-deterministic sandwich behavior, model confidence handling, deterministic fallback, or HITL gating | `docs/ai-native.md`, `docs/api_and_ai_anatomy_v4.md`, `docs/hld_document_v4.md`, `docs/lld_document_v4.md`, `docs/diagrams/README.md`, and relevant ARB/CAB notes |
| Agentive SDLC, Jira/Slack/Confluence, traceability, ADR, or DevSecOps workflow behavior | `docs/agentive_sdlc_workflow_v4.md`, `docs/w3c_traceability_v4.md`, `docs/architecture_decisions/README.md`, and relevant ADRs |
| New backlog closure or newly discovered gap | `docs/gap_todo_v4.md` |

## TDD By Layer

| Layer | Test First Evidence |
|---|---|
| Domain | Framework-free unit tests for invariants, transitions, value objects, risk scoring, and consent rules |
| Application | Use-case tests with fake ports for orchestration, persistence calls, and downstream provisioning |
| Adapter | Controller/persistence/client tests for HTTP mapping, error models, serialization, and external protocol boundaries |
| Contract | OpenAPI examples and schema validation for public/internal API behavior |
| Frontend | Component or workflow tests for user-visible states, form validation, and API error handling |
| Agentive SDLC | Temporal workflow tests for ordered handoffs and activity routing tests for Agent-FTE role ownership |
| AI harness sandwich | Unit tests for accepted, deterministic fallback, HITL-required, schema-invalid, policy-unsafe, and side-effect threshold behavior |
| ACL and provider integration | Application tests with fake provider/silver-copy/audit ports, adapter tests for provider mapping and exception taxonomy, and coverage gate evidence |

## Skill-Set Operating Rule

When using repository skills such as `hexagonal-ddd-java`, `agent-native-architecture`, or `ai-native-architecture`, this delivery standard is part of the skill execution:

- Use the skill to choose the correct architectural boundary.
- Write or update tests before finalizing behavior.
- Update the documentation row that corresponds to the changed behavior.
- Run the relevant local verifier before committing.

For AI-native changes, `docs/ai-native-pillars.md` and `docs/ai-native.md` are mandatory bibles. A change can update only one of them when the other remains accurate, but the PR evidence must state that both were reviewed.

## Local Verification

Run the verifier with an explicit path list while developing, or let CI compare the PR branch against the base branch:

```bash
python3 scripts/verify_change_evidence.py \
  identity-access/party-data-service/src/main/java/com/xbank/opf/party/application/service/TppProvisioningService.java \
  identity-access/party-data-service/src/test/java/com/xbank/opf/party/application/service/TppProvisioningServiceTest.java \
  docs/gap_todo_v4.md
```

The verifier fails production-source changes that do not include both test and documentation evidence.

Coverage-gated Java slices should also pass:

```bash
mvn -pl cognitive-layer,anti-corruption-layer,opf-nebras-java-sdk verify
```
