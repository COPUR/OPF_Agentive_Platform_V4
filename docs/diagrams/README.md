# Diagram Catalogue

The PlantUML sources in this directory are the editable source of truth. Rendered SVGs are checked in under `docs/diagrams/rendered/` for markdown consumption, with legacy duplicate SVGs kept at `docs/diagrams/` for compatibility.

## Regeneration

```bash
java -jar plantuml.jar -tsvg -o rendered docs/diagrams/*.puml
java -jar plantuml.jar -tsvg docs/diagrams/*.puml
```

## Current V3 Diagrams

| Source | Rendered SVG | Purpose |
|---|---|---|
| `c4_context_v3.puml` | `rendered/C4_Context_v3.svg` | System context across TPPs, customers, operators, MCP clients, platform services, IdP, implemented identity JWT gates, and legacy core banking. |
| `c4_container_v3.puml` | `rendered/C4_Container_v3.svg` | Container-level baseline for frontend, gateway, cognitive, resource-server identity access, AI-pattern, mediator, ACL, MCP, SDK, and storage/runtime containers. |
| `c4_component_v3.puml` | `rendered/C4_Component_v3.svg` | Component view for cognitive account access, identity-access security gates, consent lifecycle, TPP provisioning, and Agent-FTE internals. |
| `sequence_diagram_v3.puml` | `rendered/Sequence_Diagram_v3.svg` | Implemented account-access route with consent validation and local/Temporal workflow boundary. |
| `state_machine_v3.puml` | `rendered/State_Machine_v3.svg` | Consent and TPP admission state machines. |
| `tpp_admission_sequence_v3.puml` | `rendered/TPP_Admission_Sequence_v3.svg` | TPP application, reviewer decision, evidence capture, and IdP provisioning flow. |
| `developer_portal_architecture_v3.puml` | `rendered/Developer_Portal_Architecture_v3.svg` | React/Vite portal screens and current backend route alignment. |
| `ai_cognitive_architecture_v3.puml` | `rendered/AI_Cognitive_Architecture_v3.svg` | AI gateway, guardrails, cognitive workflow, 10-role Agent-FTE workforce, memory, and economics architecture. |
| `agent_identity_sequence_v3.puml` | `rendered/Agent_Identity_Sequence_v3.svg` | Agent catalogue and identity resolution through `AgentIdentityProviderPort`, local mock adapter, cost controls, memory, and future vault boundary. |
| `event_ingestion_sequence_v3.puml` | `rendered/Event_Ingestion_Sequence_v3.svg` | Kafka event ingestion through sanitizer, Agent-FTE coordinator, token budget, and memory bank. |
| `deployment_sandbox_v3.puml` | `rendered/Deployment_Sandbox_v3.svg` | Docker Compose sandbox and OpenShift baseline manifest topology. |
| `mcp_nebras_sequence_v3.puml` | `rendered/MCP_Nebras_Sequence_v3.svg` | MCP tool flow with prototype fallback and future gateway integration. |
| `nebras_sdk_class_v3.puml` | `rendered/Nebras_SDK_Class_Diagram_v3.svg` | Current Java SDK class model. |
| `nebras_sdk_sequence_v3.puml` | `rendered/Nebras_SDK_Sequence_Diagram_v3.svg` | Current SDK prototype sequence and future runtime integration points. |
