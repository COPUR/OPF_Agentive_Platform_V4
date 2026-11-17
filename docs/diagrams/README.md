# Diagram Catalogue

The PlantUML sources in this directory are the editable source of truth. Rendered SVGs are checked in under `docs/diagrams/rendered/` for markdown consumption, rendered PNGs are checked in under `docs/diagrams/rendered/png/` for presentation and visual-review workflows, and compatibility duplicate SVGs are kept at `docs/diagrams/`.

## Regeneration

```bash
java -jar plantuml.jar -tsvg -o rendered docs/diagrams/*.puml
java -jar plantuml.jar -tsvg docs/diagrams/*.puml
mkdir -p docs/diagrams/rendered/png
java -jar plantuml.jar -tpng -o rendered/png docs/diagrams/*.puml
```

## Current V4 Diagrams

| Source | Rendered SVG | Purpose |
|---|---|---|
| `opf_enterprise_context_architecture_v4.puml` | `rendered/OPF_Enterprise_Context_Architecture_v4.svg` | CEC-to-HLD enterprise context architecture showing OPF context domains, ADM-style phases, Agent1-Agent10 ownership, requirements/evidence management, and Front Deployed Engineer HITL accountability. |
| `c4_context_v4.puml` | `rendered/C4_Context_v4.svg` | System context across TPPs, customers, operators, MCP clients, platform services, IdP, implemented identity JWT gates, and BaaS provider core APIs. |
| `c4_container_v4.puml` | `rendered/C4_Container_v4.svg` | Container-level baseline for frontend, gateway, cognitive, resource-server identity access, AI-pattern, mediator, ACL, MCP, SDK, and storage/runtime containers. |
| `c4_component_v4.puml` | `rendered/C4_Component_v4.svg` | Component view for cognitive account access, identity-access security gates, consent lifecycle, TPP provisioning, Agent-FTE internals, and implemented semantic-cache gate ports/adapters. |
| `sequence_diagram_v4.puml` | `rendered/Sequence_Diagram_v4.svg` | Implemented account-access route with consent validation and local/Temporal workflow boundary. |
| `state_machine_v4.puml` | `rendered/State_Machine_v4.svg` | Consent and TPP admission state machines. |
| `tpp_admission_sequence_v4.puml` | `rendered/TPP_Admission_Sequence_v4.svg` | TPP application, reviewer decision, evidence capture, and IdP provisioning flow. |
| `developer_portal_architecture_v4.puml` | `rendered/Developer_Portal_Architecture_v4.svg` | React/Vite portal screens and current backend route alignment. |
| `ai_cognitive_architecture_v4.puml` | `rendered/AI_Cognitive_Architecture_v4.svg` | AI gateway, guardrails, deterministic semantic-cache reuse gate, cognitive workflow, 10-role Agent-FTE workforce, memory, and economics architecture. |
| `ai_security_control_plane_v4.puml` | `rendered/AI_Security_Control_Plane_v4.svg` | Explicit AI Security control plane for prompt injection, streaming DLP, context poisoning, tool allow-lists, compliance gates, HITL escalation, memory writes, and evidence. |
| `probabilistic_deterministic_sandwich_model_v4.puml` | `rendered/Probabilistic_Deterministic_Sandwich_Model_v4.svg` | Deterministic admission, deterministic reuse/semantic cache, probabilistic reasoning, deterministic exit, validated contract, evidence, and memory rules for converting AI output into governed behavior. |
| `probabilistic_deterministic_sandwich_sequence_v4.puml` | `rendered/Probabilistic_Deterministic_Sandwich_Sequence_v4.svg` | Runtime sequence for MCP/Agent-FTE request admission, AI Security, semantic-cache hit/miss/stale routing, probabilistic reasoning, sandwich exit, evidence, memory write, deterministic fallback, and HITL escalation. |
| `semantic_cache_gate_component_v4.puml` | `rendered/Semantic_Cache_Gate_Component_v4.svg` | Component view for the implemented deterministic reuse path: sanitizer, AI Security, cache-key policy, embedding generation, scoped store port, telemetry port, model route, and sandwich write-back. |
| `semantic_cache_route_sequence_v4.puml` | `rendered/Semantic_Cache_Route_Sequence_v4.svg` | Runtime sequence for semantic-cache HIT, MISS, STALE, BYPASS, WRITE_REJECTED, and STORED decisions before and after model routing. |
| `opf_use_case_exception_paths_v4.puml` | `rendered/OPF_Use_Case_Exception_Paths_v4.svg` | Technical and business exception operating model for OPF use cases, showing detect, classify, contain, recover, evidence, and learn paths. |
| `ai_native_bible_governance_v4.puml` | `rendered/AI_Native_Bible_Governance_v4.svg` | Governance view showing paired AI-native bibles, CODEX/HLD/LLD/data/integration docs, ARB/CAB evidence, harness controls, Agent-FTE execution, and traceable evidence. |
| `agent_identity_sequence_v4.puml` | `rendered/Agent_Identity_Sequence_v4.svg` | Agent catalogue and identity resolution through `AgentIdentityProviderPort`, local mock adapter, cost controls, memory, and future vault boundary. |
| `event_ingestion_sequence_v4.puml` | `rendered/Event_Ingestion_Sequence_v4.svg` | Kafka event ingestion through sanitizer, Agent-FTE coordinator, token budget, and memory bank. |
| `deployment_sandbox_v4.puml` | `rendered/Deployment_Sandbox_v4.svg` | Docker Compose sandbox and OpenShift baseline manifest topology. |
| `mcp_nebras_sequence_v4.puml` | `rendered/MCP_Nebras_Sequence_v4.svg` | MCP tool flow with prototype fallback and future gateway integration. |
| `mcp_nebras_agentive_platform_flow_v4.puml` | `rendered/MCP_Nebras_Agentive_Platform_Flow_v4.svg` | End-to-end MCP Nebras to Agentive Platform AI-native flow showing MCP gateway admission, AI Security, deterministic semantic-cache reuse, AI Gateway/model routing, sandwich exit, Agent-FTE execution, OPF domains, BaaS provider ACL, and trace/epoch evidence. |
| `model_agnostic_mcp_agent_communication_v4.puml` | `rendered/Model_Agnostic_MCP_Agent_Communication_v4.svg` | Model-agnostic MCP agent communication across tool boundary, harness policy, deterministic semantic-cache reuse, model routing, Temporal execution, memory, evidence, OPF services, and BaaS provider ACL. |
| `nebras_sdk_class_v4.puml` | `rendered/Nebras_SDK_Class_Diagram_v4.svg` | Current Java SDK class model. |
| `nebras_sdk_sequence_v4.puml` | `rendered/Nebras_SDK_Sequence_Diagram_v4.svg` | Current SDK prototype sequence and future runtime integration points. |
| `baas_provider_c4_context_v4.puml` | `rendered/BaaS_Provider_C4_Context_v4.svg` | C4 context for integrating OPF with BaaS provider as the provider system of record. |
| `baas_provider_c4_container_v4.puml` | `rendered/BaaS_Provider_C4_Container_v4.svg` | Minimal container topology across channels, OPF regulated facade, ACL boundary, BaaS provider estate, and control/evidence services. |
| `baas_provider_c4_component_v4.puml` | `rendered/BaaS_Provider_C4_Component_v4.svg` | Component-level hexagonal design for OPF controllers, use cases, BaaS provider ACL ports, adapters, and audit/outbox. |
| `opf_cec_to_hld_progression_v4.puml` | `rendered/OPF_CEC_To_HLD_Progression_v4.svg` | CEC-to-HLD progression showing the audience-specific layers from investment thesis to LLD contracts and run evidence. |
| `opf_bounded_context_component_map_v4.puml` | `rendered/OPF_Bounded_Context_Component_Map_v4.svg` | Minimal bounded-context component map for identity/consent, resource access, payment orchestration, provider ACL, and evidence/operations. |
| `opf_resource_access_c4_component_v4.puml` | `rendered/OPF_Resource_Access_C4_Component_v4.svg` | Wire-light C4 component view for resource access controllers, authorization, aggregation, outbound ports, adapters, TDD focus, and NFR evidence. |
| `opf_payment_c4_component_v4.puml` | `rendered/OPF_Payment_C4_Component_v4.svg` | Wire-light C4 component view for payment command handling, saga orchestration, provider payment port, outbox/status projection, tests, and NFRs. |
| `opf_acl_provider_c4_component_v4.puml` | `rendered/OPF_ACL_Provider_C4_Component_v4.svg` | Wire-light C4 component view for typed ACL ports, mapper, resilience adapter, provider API facade, contract tests, security, and operations. |
| `opf_acl_ddd_tactical_model_v4.puml` | `rendered/OPF_ACL_DDD_Tactical_Model_v4.svg` | Tactical DDD view for the implemented ACL account-query slice: inbound controller, primary port, application service, domain records, provider/silver-copy/audit ports, 12-factor resilience config, and 86% TDD gate. |
| `opf_agentive_evidence_c4_component_v4.puml` | `rendered/OPF_Agentive_Evidence_C4_Component_v4.svg` | Wire-light C4 component view for Jira intake, semantic-cache gate, model router, memory boundary, publication adapters, guardrails, economics, and audit. |
| `opf_technology_control_spine_v4.puml` | `rendered/OPF_Technology_Control_Spine_v4.svg` | CEC-to-HLD technology control spine from Jira/Nebras demand through gateway controls, deterministic reuse, Agent-FTE delivery, domain execution, and evidence publication. |
| `opf_agent_fte_operating_model_v4.puml` | `rendered/OPF_Agent_FTE_Operating_Model_v4.svg` | Agent-FTE operating model across demand/accountability, workforce responsibilities, and model-agnostic harness controls. |
| `agent_fte_component_demand_timing_v4.puml` | `rendered/Agent_FTE_Component_Demand_Timing_v4.svg` | Component UML view of eager-demand, on-demand, and load-demand Agent-FTE activation timing across harness, Temporal, memory, evidence, and HITL controls. |
| `opf_data_memory_lifecycle_v4.puml` | `rendered/OPF_Data_Memory_Lifecycle_v4.svg` | Data lifecycle view for BaaS provider source data, consent visibility, silver copies, outbox, memory banks, semantic-cache gate/store, evidence, retention, and memory freeze controls. |
| `opf_agent_roi_scorecard_v4.puml` | `rendered/OPF_Agent_ROI_Scorecard_v4.svg` | Agent ROI scorecard for speed, quality, risk, economics, reuse, and cost-per-approved-package governance. |
| `opf_agent_skill_promotion_spine_v4.puml` | `rendered/OPF_Agent_Skill_Promotion_Spine_v4.svg` | Agent skill promotion spine for deployment outcomes, Agent5 proposal, Jira HITL gate, approved memory/skill update, and audit rollback records. |
| `baas_provider_resource_access_sequence_v4.puml` | `rendered/BaaS_Provider_Resource_Access_Sequence_v4.svg` | Consent-bound account/loan resource access through IDAP, OPF use cases, ACL, and BaaS provider. |
| `baas_provider_payment_loan_sequence_v4.puml` | `rendered/BaaS_Provider_Payment_Loan_Sequence_v4.svg` | Loan read and payment submission flows with mediator/outbox and BaaS provider ACL adapters. |
| `baas_provider_cicd_pipeline_v4.puml` | `rendered/BaaS_Provider_CICD_Pipeline_v4.svg` | DevSecOps CI/CD gates for OPF and BaaS provider integration. |
| `agentive_sdlc_workflow_v4.puml` | `rendered/Agentive_SDLC_Workflow_v4.svg` | Jira PRD/BRD to production evidence workflow across Agent1-Agent10, Slack, Jira HITL, Confluence, CI/CD, and memory updates. |
| `agent_sdlc_adm_role_sequence_v4.puml` | `rendered/Agent_SDLC_ADM_Role_Sequence_v4.svg` | Sequence view mapping motivation through ADM phases and SDLC stages, with Agent-FTE role ownership and feedback loops. |
| `agentive_sdlc_traceability_v4.puml` | `rendered/Agentive_W3C_Traceability_v4.svg` | W3C trace context, epoch fields, and evidence propagation across Jira, Temporal, agents, Slack, Git, CI/CD, Confluence, runtime, and memory. |
| `agentive_devsecops_pipeline_v4.puml` | `rendered/Agentive_DevSecOps_Pipeline_v4.svg` | OPF DevSecOps gates for tests, contracts, docs, security scans, HITL approval, Confluence publication, GitOps, and runtime evidence. |
| `agent_economy_control_loop_v4.puml` | `rendered/Agent_Economy_Control_Loop_v4.svg` | Agent-FTE economics control loop for prompt optimization policy, semantic-cache reuse, model routing, budget pre-checks, guardrails, memory telemetry, and HITL evidence. |
| `cec_agentive_investment_strategy_v4.puml` | `rendered/CEC_Agentive_Investment_Strategy_v4.svg` | CEC-level investment strategy linking CBUAE Open Finance, agentic AI adoption, AI risk oversight, Agent-FTE delivery, control evidence, and ROI telemetry. |
| `togaf_adm_cycle_v4.puml` | `rendered/TOGAF_ADM_Cycle_v4.svg` | TOGAF 10 ADM Cycle (Preliminary + Phases A–H + Requirements Management) mapped to V4 Epics `#1`–`#12`, Waves 1–3, and Agent1–Agent10 governance. |
