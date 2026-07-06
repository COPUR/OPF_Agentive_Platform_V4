# ADR-0005: Treat AI-Native Bibles As Canonical Architecture Controls

## Status
Accepted

## Context

OPF_Agentive_Platform_V4 now has two canonical AI-native documents: the strategic pillars bible and the runtime MCP communication bible. The platform also added explicit Agent-FTE demand timing and ADM/SDLC role sequencing. Without a formal decision, HLD, LLD, CAB, ARB, integration, data, and ACL documents can drift away from these control documents.

## Decision

`docs/ai-native-pillars.md` is the canonical strategic AI-native architecture bible. `docs/ai-native.md` is the canonical runtime communication bible for model-agnostic MCP, harness, memory, HITL, traceability, epoch evidence, and kill-switch behavior.

Every AI, agent, model, memory, MCP, prompt/data-safety, or agent-governance change must review both bibles. A change can update only one when the other remains accurate, but PR evidence must state that both were reviewed.

## Consequences

- HLD/LLD, ARB/CAB, integration, data, ACL, and CODEX docs share one AI-native source of truth.
- Agent-FTE workflows remain model agnostic and harness governed.
- Diagram updates must include SVG and PNG renders when a PlantUML source changes.
- CAB and ARB can evaluate AI changes against strategy, runtime controls, and evidence together.

## Related Artifacts

- [AI-Native Architecture Pillars Bible](../ai-native-pillars.md)
- [AI-Native MCP Agent Communication Bible](../ai-native.md)
- [AI-Native Bible Governance Diagram](../diagrams/rendered/AI_Native_Bible_Governance_v4.svg)
- [Agent-FTE Component Demand Timing](../diagrams/rendered/Agent_FTE_Component_Demand_Timing_v4.svg)
- [Agent ADM/SDLC Role Sequence](../diagrams/rendered/Agent_SDLC_ADM_Role_Sequence_v4.svg)
