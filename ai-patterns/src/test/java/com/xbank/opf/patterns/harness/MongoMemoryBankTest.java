package com.xbank.opf.patterns.harness;

import com.xbank.opf.patterns.fte.AgentFteRole;
import com.xbank.opf.patterns.fte.economics.FteEconomicsProfile;
import com.xbank.opf.patterns.fte.identity.domain.AgentIdentityProfile;
import org.junit.jupiter.api.Test;
import org.springframework.data.mongodb.MongoDatabaseFactory;
import org.springframework.data.mongodb.core.MongoExceptionTranslator;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;

import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class MongoMemoryBankTest {

    @Test
    void savesMessagesAndFteDataPerSessionAndHandlesMissingSessions() {
        InMemoryMongoTemplate mongoTemplate = new InMemoryMongoTemplate();
        MongoMemoryBank memoryBank = new MongoMemoryBank(mongoTemplate);

        assertTrue(memoryBank.getHistory("missing-session").isEmpty());
        assertNotNull(memoryBank.getFteData("missing-session"));

        AiMessage first = new AiMessage();
        first.setRole("user");
        first.setContent("Check consent status");
        first.setTimestamp(Instant.parse("2026-12-04T10:00:00Z"));
        AiMessage second = new AiMessage("assistant", "Consent is active");

        memoryBank.saveMessage("session-1", first);
        memoryBank.saveMessage("session-1", second);

        List<AiMessage> history = memoryBank.getHistory("session-1");
        assertEquals(2, history.size());
        assertEquals("user", history.get(0).getRole());
        assertEquals("Check consent status", history.get(0).getContent());
        assertEquals(Instant.parse("2026-12-04T10:00:00Z"), history.get(0).getTimestamp());
        assertEquals("Consent is active", history.get(1).getContent());

        AgentFteData fteData = new AgentFteData(AgentFteRole.BUSINESS_ARCHITECT, "Agent4");
        fteData.setRole(AgentFteRole.OPF_MICROSERVICE_ARCHITECT);
        fteData.setFteName("Agent6");
        fteData.setEfficiencyScore(0.95);
        fteData.setEconomicsProfile(new FteEconomicsProfile());
        fteData.setEmployeeSkills(new HashMap<>(Map.of("hexagonal-ddd", 5)));
        fteData.updateSkill("fapi2", 4);
        AgentIdentityProfile identity = new AgentIdentityProfile(
                "agent6@xbank.ae",
                "EMP-006",
                "agent6-gh",
                "jira-6",
                "vault/agent6",
                Set.of("OPF_READ")
        );
        identity.setCorporateEmail("agent6@xbank.ae");
        identity.setEmployeeId("EMP-006");
        identity.setGithubUsername("agent6-gh");
        identity.setJiraAccountId("jira-6");
        identity.setCredentialVaultPath("vault/agent6");
        assertEquals("agent6-gh", identity.getGithubUsername());
        assertEquals("jira-6", identity.getJiraAccountId());
        assertEquals("vault/agent6", identity.getCredentialVaultPath());
        fteData.setIdentityProfile(identity);

        memoryBank.updateFteData("session-2", fteData);
        memoryBank.updateFteData("session-2", fteData);

        AgentFteData loaded = memoryBank.getFteData("session-2");
        assertEquals(AgentFteRole.OPF_MICROSERVICE_ARCHITECT, loaded.getRole());
        assertEquals("Agent6", loaded.getFteName());
        assertEquals(0.95, loaded.getEfficiencyScore());
        assertEquals(5, loaded.getEmployeeSkills().get("hexagonal-ddd"));
        assertEquals(4, loaded.getEmployeeSkills().get("fapi2"));
        assertSame(identity, loaded.getIdentityProfile());

        SessionMemory memory = new SessionMemory();
        memory.setSessionId("session-3");
        memory.setMessages(List.of(second));
        memory.setFteData(loaded);
        assertEquals("session-3", memory.getSessionId());
        assertEquals(1, memory.getMessages().size());
        assertSame(loaded, memory.getFteData());
    }

    private static final class InMemoryMongoTemplate extends MongoTemplate {
        private final Map<String, SessionMemory> store = new HashMap<>();

        InMemoryMongoTemplate() {
            super(stubFactory());
        }

        private static MongoDatabaseFactory stubFactory() {
            MongoDatabaseFactory factory = mock(MongoDatabaseFactory.class);
            when(factory.getExceptionTranslator()).thenReturn(new MongoExceptionTranslator());
            return factory;
        }

        @Override
        @SuppressWarnings("unchecked")
        public <T> T findOne(Query query, Class<T> entityClass) {
            Object sessionId = query.getQueryObject().get("sessionId");
            return (T) store.get(String.valueOf(sessionId));
        }

        @Override
        public <T> T save(T objectToSave) {
            if (objectToSave instanceof SessionMemory sessionMemory) {
                store.put(sessionMemory.getSessionId(), sessionMemory);
            }
            return objectToSave;
        }
    }
}
