package com.xbank.opf.patterns.fte;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class AgentFteCatalogTest {
    @Test
    void catalogDefinesTenEmployedAgentFtes() {
        assertEquals(10, AgentFteCatalog.definitions().size());
        assertEquals(10, AgentFteRole.values().length);
    }

    @Test
    void catalogDefinesAgentsSixThroughTenWithRequestedSpecialisms() {
        assertAgent(
                AgentFteRole.OPF_MICROSERVICE_ARCHITECT,
                6,
                "OPF Microservices Layer HLD/LLD Software Architect",
                "https://github.com/iluwatar/java-design-patterns"
        );
        assertAgent(
                AgentFteRole.DEVSECOPS_ARCHITECT,
                7,
                "FullStack Brand Agnostic DevSecOps Architect",
                "https://github.com/devsecops/awesome-devsecops"
        );
        assertAgent(
                AgentFteRole.DATA_ARCHITECT,
                8,
                "OPF Data Architect",
                "https://github.com/microservices-patterns/ftgo-application"
        );
        assertAgent(
                AgentFteRole.SRE_ARCHITECT,
                9,
                "OPF SRE Architect",
                "https://github.com/quantmind/awesome-open-finance"
        );
        assertAgent(
                AgentFteRole.BUSINESS_ARCHITECT,
                10,
                "OPF Business Architect",
                "https://github.com/ozoneapi/nebras-api-specs"
        );
    }

    @Test
    void sreDoraAgentFiveCollaboratesWithDevSecOpsAgentSeven() {
        AgentFteCatalog.AgentFteDefinition definition =
                AgentFteCatalog.definitionFor(AgentFteRole.CODE_AUDIT_TELEMETRY);

        assertEquals("Agent 5: SRE, DORA Metrics & Code Audit Telemetry", definition.displayName());
        assertTrue(definition.collaborators().contains(AgentFteRole.DEVSECOPS_ARCHITECT));
    }

    private void assertAgent(
            AgentFteRole role,
            int agentNumber,
            String displayName,
            String expectedSkillSource
    ) {
        AgentFteCatalog.AgentFteDefinition definition = AgentFteCatalog.definitionFor(role);

        assertEquals(agentNumber, definition.agentNumber());
        assertEquals(displayName, definition.displayName());
        assertTrue(definition.skillSources().contains(expectedSkillSource));
        assertTrue(definition.systemPrompt().contains(displayName));
    }
}
