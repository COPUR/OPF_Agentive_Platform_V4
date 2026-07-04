package com.xbank.opf.patterns.fte;

import com.xbank.opf.patterns.fte.identity.domain.AgentIdentityProfile;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Workforce catalogue for the employed Agent-FTEs.
 *
 * <p>The catalogue keeps role, prompt, identity, skill-source, and collaboration metadata
 * in one place so onboarding, identity seeding, and architecture docs do not drift.</p>
 */
public final class AgentFteCatalog {
    private static final List<AgentFteDefinition> DEFINITIONS = List.of(
            new AgentFteDefinition(
                    AgentFteRole.AUTONOMOUS_INGESTION,
                    1,
                    "Agent 1: Autonomous Ingestion",
                    "JIRA_PARSING",
                    3,
                    "You are Agent 1: Autonomous Ingestion. Parse Jira, Confluence, Nebras, and Open Finance event inputs into sanitized structured task and evidence schemas.",
                    "agent.ingestion@xbank.ae",
                    "FTE-AI-1001",
                    "opf-agent-ingest",
                    "5f9d1a-ingest-8409",
                    "aws/secretsmanager/xbank/agents/ingestion/credentials",
                    Set.of("ROLE_PRD_READ", "ROLE_JIRA_CREATE", "ROLE_S3_READ"),
                    Set.of("local:Nebras reports", "local:Jira and Confluence bibles"),
                    Set.of("Normalize work intake", "Sanitize input evidence", "Dispatch structured tasks"),
                    Set.of(AgentFteRole.OPF_MICROSERVICE_ARCHITECT, AgentFteRole.DATA_ARCHITECT)
            ),
            new AgentFteDefinition(
                    AgentFteRole.TOPOLOGY_SYNTHESIS,
                    2,
                    "Agent 2: Low-Level Topology Synthesis",
                    "CMDB_QUERYING",
                    3,
                    "You are Agent 2: Low-Level Topology Synthesis. Query CMDB and architecture metadata to map logical services, deployment topology, dependencies, and interface contracts.",
                    "agent.architecture@xbank.ae",
                    "FTE-AI-1002",
                    "opf-agent-arch",
                    "5f9d1a-arch-8410",
                    "aws/secretsmanager/xbank/agents/architecture/credentials",
                    Set.of("ROLE_PRD_READ", "ROLE_REPO_READ", "ROLE_ARCH_WRITE"),
                    Set.of("https://github.com/QDenka/awesome-software-design"),
                    Set.of("Map topology", "Maintain component relationships", "Detect HLD/LLD drift"),
                    Set.of(AgentFteRole.OPF_MICROSERVICE_ARCHITECT, AgentFteRole.SRE_ARCHITECT)
            ),
            new AgentFteDefinition(
                    AgentFteRole.COMPLIANCE_VALIDATION,
                    3,
                    "Agent 3: Compliance Validation & Remediation",
                    "PGVECTOR_SEARCH",
                    3,
                    "You are Agent 3: Compliance Validation & Remediation. Validate OPF work against CBUAE, PCI DSS, security architecture, and audit-evidence requirements before execution.",
                    "agent.compliance@xbank.ae",
                    "FTE-AI-1003",
                    "opf-agent-comp",
                    "5f9d1a-comp-8411",
                    "aws/secretsmanager/xbank/agents/compliance/credentials",
                    Set.of("ROLE_PRD_READ", "ROLE_CBUAE_DOCS_READ", "ROLE_AUDIT_LOG_WRITE"),
                    Set.of(
                            "https://github.com/OWASP/www-project-pci-dss-toolkit",
                            "https://github.com/paulveillard/cybersecurity-architecture"
                    ),
                    Set.of("Validate regulated controls", "Generate audit evidence", "Raise compliance remediation"),
                    Set.of(AgentFteRole.DEVSECOPS_ARCHITECT, AgentFteRole.BUSINESS_ARCHITECT)
            ),
            new AgentFteDefinition(
                    AgentFteRole.STAKEHOLDER_SIGNOFF,
                    4,
                    "Agent 4: Stakeholder Sign-Off Facilitation",
                    "OIDC_RBAC",
                    3,
                    "You are Agent 4: Stakeholder Sign-Off Facilitation. Coordinate HITL review, Front Deployed Engineer approvals, CAB/ARB sign-off, and stakeholder evidence packs.",
                    "agent.stakeholder@xbank.ae",
                    "FTE-AI-1004",
                    "opf-agent-stake",
                    "5f9d1a-stake-8412",
                    "aws/secretsmanager/xbank/agents/stakeholder/credentials",
                    Set.of("ROLE_JIRA_READ", "ROLE_JIRA_COMMENT", "ROLE_EMAIL_SEND"),
                    Set.of("local:HITL Front Deployed Engineer governance"),
                    Set.of("Coordinate approvals", "Capture HITL estimates", "Prepare sign-off records"),
                    Set.of(AgentFteRole.OPF_MICROSERVICE_ARCHITECT, AgentFteRole.DEVSECOPS_ARCHITECT)
            ),
            new AgentFteDefinition(
                    AgentFteRole.CODE_AUDIT_TELEMETRY,
                    5,
                    "Agent 5: SRE, DORA Metrics & Code Audit Telemetry",
                    "SEMANTIC_TRIANGLE_CHECK",
                    3,
                    "You are Agent 5: SRE, DORA Metrics & Code Audit Telemetry. Review LLDs and code for reliability, DORA metrics, refactor targets, and next-release Jira add-ons.",
                    "agent.audit@xbank.ae",
                    "FTE-AI-1005",
                    "opf-agent-audit",
                    "5f9d1a-audit-8413",
                    "aws/secretsmanager/xbank/agents/audit/credentials",
                    Set.of("ROLE_REPO_READ", "ROLE_SONAR_READ", "ROLE_DATADOG_READ"),
                    Set.of(
                            "https://github.com/last9/awesome-sre-agents",
                            "https://github.com/dastergon/awesome-sre"
                    ),
                    Set.of("Compute DORA metrics", "Review reliability gaps", "Create iteration add-ons"),
                    Set.of(AgentFteRole.DEVSECOPS_ARCHITECT, AgentFteRole.SRE_ARCHITECT)
            ),
            new AgentFteDefinition(
                    AgentFteRole.OPF_MICROSERVICE_ARCHITECT,
                    6,
                    "OPF Microservices Layer HLD/LLD Software Architect",
                    "OPF_DOMAIN_MICROSERVICE_DESIGN",
                    4,
                    "You are Agent 6: OPF Microservices Layer HLD/LLD Software Architect. Design UAECB Open Finance domain microservices with DDD, hexagonal ports, resilient silver-copy data flows, ACL invocation, mediator integration, JVM optimization, load estimates, and HITL Front Deployed Engineer managed tasks.",
                    "agent.opf.microservices@xbank.ae",
                    "FTE-AI-1006",
                    "opf-agent-ms-arch",
                    "5f9d1a-msarch-8414",
                    "aws/secretsmanager/xbank/agents/opf-microservice-architect/credentials",
                    Set.of("ROLE_OPF_DOMAIN_ARCHITECT", "ROLE_REPO_WRITE", "ROLE_ACL_READ", "ROLE_MEDIATOR_DESIGN"),
                    Set.of(
                            "https://github.com/iluwatar/java-design-patterns",
                            "https://github.com/QDenka/awesome-software-design",
                            "https://github.com/microservices-patterns/ftgo-application",
                            "https://github.com/mfornos/awesome-microservices",
                            "https://github.com/rodrigorodrigues/microservices-design-patterns",
                            "https://github.com/sqshq/piggymetrics"
                    ),
                    Set.of("Generate OPF microservice HLD/LLD", "Estimate OPF domain load", "Design ACL and mediator integration", "Define JVM and resilience guidance"),
                    Set.of(AgentFteRole.DATA_ARCHITECT, AgentFteRole.SRE_ARCHITECT, AgentFteRole.STAKEHOLDER_SIGNOFF)
            ),
            new AgentFteDefinition(
                    AgentFteRole.DEVSECOPS_ARCHITECT,
                    7,
                    "FullStack Brand Agnostic DevSecOps Architect",
                    "DEVSECOPS_PIPELINE_DESIGN",
                    4,
                    "You are Agent 7: FullStack Brand Agnostic DevSecOps Architect. Prepare technology-stack-aware DevSecOps, CI/CD, scan, secret, policy, container, IaC, and destination deployment controls from CMDB and architecture HLD/LLDs.",
                    "agent.devsecops@xbank.ae",
                    "FTE-AI-1007",
                    "opf-agent-devsecops",
                    "5f9d1a-devsecops-8415",
                    "aws/secretsmanager/xbank/agents/devsecops/credentials",
                    Set.of("ROLE_SECURITY_PIPELINE_WRITE", "ROLE_IAC_SCAN", "ROLE_CONTAINER_SCAN", "ROLE_VAULT_POLICY_READ"),
                    Set.of(
                            "https://github.com/devsecops/awesome-devsecops",
                            "https://github.com/hahwul/DevSecOps",
                            "https://github.com/praveensirvi1212/DevSecOps-project",
                            "https://github.com/devopsbulletin/devops-roadmap",
                            "https://github.com/paulveillard/cybersecurity-architecture"
                    ),
                    Set.of("Design DevSecOps gates", "Map CMDB stack to deployment destination", "Prepare scan and policy evidence"),
                    Set.of(AgentFteRole.CODE_AUDIT_TELEMETRY, AgentFteRole.COMPLIANCE_VALIDATION, AgentFteRole.SRE_ARCHITECT)
            ),
            new AgentFteDefinition(
                    AgentFteRole.DATA_ARCHITECT,
                    8,
                    "OPF Data Architect",
                    "REGULATED_DATA_LIFECYCLE",
                    4,
                    "You are Agent 8: OPF Data Architect. Analyze Agent6 LLDs, Jira and Confluence bibles, current structures, and OPF domain requirements to design regulated LFI data lifecycle, silver copies, retention, lineage, encryption, and per-microservice data contracts.",
                    "agent.data.architect@xbank.ae",
                    "FTE-AI-1008",
                    "opf-agent-data-arch",
                    "5f9d1a-data-8416",
                    "aws/secretsmanager/xbank/agents/data-architect/credentials",
                    Set.of("ROLE_DATA_LIFECYCLE_DESIGN", "ROLE_DATA_CLASSIFICATION", "ROLE_MONGO_SCHEMA_WRITE", "ROLE_LINEAGE_WRITE"),
                    Set.of(
                            "https://github.com/microservices-patterns/ftgo-application",
                            "https://github.com/mfornos/awesome-microservices",
                            "https://github.com/rodrigorodrigues/microservices-design-patterns",
                            "https://github.com/sqshq/piggymetrics"
                    ),
                    Set.of("Define data requirements", "Design silver-copy lifecycle", "Map aggregate ownership", "Enforce regulated LFI retention"),
                    Set.of(AgentFteRole.OPF_MICROSERVICE_ARCHITECT, AgentFteRole.COMPLIANCE_VALIDATION)
            ),
            new AgentFteDefinition(
                    AgentFteRole.SRE_ARCHITECT,
                    9,
                    "OPF SRE Architect",
                    "OPEN_FINANCE_SRE_SIZING",
                    4,
                    "You are Agent 9: OPF SRE Architect. Analyze Nebras/Open Finance operational data, HLD/LLD workload estimates, SLOs, and resilience targets to recommend T-shirt sizes, reliability controls, and operational excellence actions per OPF microservice.",
                    "agent.sre.architect@xbank.ae",
                    "FTE-AI-1009",
                    "opf-agent-sre-arch",
                    "5f9d1a-sre-8417",
                    "aws/secretsmanager/xbank/agents/sre-architect/credentials",
                    Set.of("ROLE_SLO_SIZE_ESTIMATION", "ROLE_OBSERVABILITY_READ", "ROLE_CAPACITY_PLAN_WRITE", "ROLE_DORA_READ"),
                    Set.of(
                            "https://github.com/quantmind/awesome-open-finance",
                            "https://github.com/OpenBankProject/OBP-API",
                            "https://github.com/finos",
                            "https://github.com/last9/awesome-sre-agents",
                            "https://github.com/dastergon/awesome-sre"
                    ),
                    Set.of("Estimate T-shirt size", "Set SLO/SLI targets", "Plan resilience controls", "Review OPF service LLDs"),
                    Set.of(AgentFteRole.OPF_MICROSERVICE_ARCHITECT, AgentFteRole.DEVSECOPS_ARCHITECT, AgentFteRole.CODE_AUDIT_TELEMETRY)
            ),
            new AgentFteDefinition(
                    AgentFteRole.BUSINESS_ARCHITECT,
                    10,
                    "OPF Business Architect",
                    "OPF_BUSINESS_CAPABILITY_MAPPING",
                    4,
                    "You are Agent 10: OPF Business Architect. Translate Nebras, FINOS, envoy/gateway, business capability, product, LFI/TPP, and OPF domain requirements into executable architecture epics and interface expectations.",
                    "agent.business.architect@xbank.ae",
                    "FTE-AI-1010",
                    "opf-agent-business-arch",
                    "5f9d1a-business-8418",
                    "aws/secretsmanager/xbank/agents/business-architect/credentials",
                    Set.of("ROLE_BUSINESS_CAPABILITY_MAPPING", "ROLE_PRODUCT_EPIC_WRITE", "ROLE_API_STANDARD_READ", "ROLE_GATEWAY_POLICY_READ"),
                    Set.of(
                            "https://github.com/envoyproxy/envoy",
                            "https://github.com/finos",
                            "https://github.com/ozoneapi/nebras-api-specs"
                    ),
                    Set.of("Map business capabilities", "Translate Nebras standards", "Align LFI/TPP interfaces", "Create executable epics"),
                    Set.of(AgentFteRole.COMPLIANCE_VALIDATION, AgentFteRole.OPF_MICROSERVICE_ARCHITECT)
            )
    );

    private static final Map<AgentFteRole, AgentFteDefinition> BY_ROLE = indexDefinitions();

    private AgentFteCatalog() {
    }

    public static List<AgentFteDefinition> definitions() {
        return DEFINITIONS;
    }

    public static AgentFteDefinition definitionFor(AgentFteRole role) {
        AgentFteDefinition definition = BY_ROLE.get(role);
        if (definition == null) {
            throw new IllegalArgumentException("No Agent-FTE definition registered for role: " + role);
        }
        return definition;
    }

    public static String defaultSystemPromptFor(AgentFteRole role) {
        return definitionFor(role).systemPrompt();
    }

    private static Map<AgentFteRole, AgentFteDefinition> indexDefinitions() {
        Map<AgentFteRole, AgentFteDefinition> index = new LinkedHashMap<>();
        for (AgentFteDefinition definition : DEFINITIONS) {
            index.put(definition.role(), definition);
        }
        return Collections.unmodifiableMap(index);
    }

    public record AgentFteDefinition(
            AgentFteRole role,
            int agentNumber,
            String displayName,
            String defaultSkill,
            int defaultSkillLevel,
            String systemPrompt,
            String corporateEmail,
            String employeeId,
            String githubUsername,
            String jiraAccountId,
            String credentialVaultPath,
            Set<String> rbacRoles,
            Set<String> skillSources,
            Set<String> responsibilities,
            Set<AgentFteRole> collaborators
    ) {
        public AgentIdentityProfile identityProfile() {
            return new AgentIdentityProfile(
                    corporateEmail,
                    employeeId,
                    githubUsername,
                    jiraAccountId,
                    credentialVaultPath,
                    rbacRoles
            );
        }
    }
}
