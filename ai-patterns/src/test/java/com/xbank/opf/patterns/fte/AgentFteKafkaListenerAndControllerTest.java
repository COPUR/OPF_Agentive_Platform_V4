package com.xbank.opf.patterns.fte;

import com.xbank.opf.patterns.evolution.EvolutionActivitiesImpl;
import com.xbank.opf.patterns.fte.config.FteProperties;
import com.xbank.opf.patterns.harness.AgentFteData;
import com.xbank.opf.patterns.harness.AiMessage;
import com.xbank.opf.patterns.harness.MemoryBank;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.core.ProducerFactory;
import org.springframework.kafka.support.SendResult;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;

class AgentFteKafkaListenerAndControllerTest {

    @Test
    void kafkaListenerPublishesSuccessAndFailureResults() {
        FteProperties properties = new FteProperties();
        properties.getKafka().setExecuteTopic("opf.execute");
        properties.getKafka().setResultTopic("opf.result");
        properties.getKafka().setGroupId("opf-group");
        assertEquals("opf.execute", properties.getKafka().getExecuteTopic());
        assertEquals("opf.result", properties.getKafka().getResultTopic());
        assertEquals("opf-group", properties.getKafka().getGroupId());

        FteHarnessCoordinator coordinator = new FteHarnessCoordinator(null, null, null, null, null) {
            @Override
            public String dispatchTask(AgentFteRole role, String taskPrompt) {
                if ("fail".equals(taskPrompt)) {
                    throw new IllegalStateException("agent error");
                }
                return "DONE:" + role.name() + ":" + taskPrompt;
            }
        };
        RecordingKafkaTemplate kafkaTemplate = new RecordingKafkaTemplate();
        AgentFteKafkaListener listener = new AgentFteKafkaListener(coordinator, kafkaTemplate, properties);

        listener.consumeTask(Map.of(
                "role", "business_architect",
                "prompt", "Analyze PRD",
                "correlationId", "corr-1"
        ));
        assertEquals(1, kafkaTemplate.sent.size());
        assertEquals("opf.result", kafkaTemplate.sent.get(0).topic());
        assertEquals("SUCCESS", kafkaTemplate.sent.get(0).payload().get("status"));
        assertEquals("DONE:BUSINESS_ARCHITECT:Analyze PRD", kafkaTemplate.sent.get(0).payload().get("response"));

        listener.consumeTask(Map.of(
                "role", "business_architect",
                "prompt", "fail",
                "correlationId", "corr-2"
        ));
        assertEquals(2, kafkaTemplate.sent.size());
        assertEquals("FAILURE", kafkaTemplate.sent.get(1).payload().get("status"));
        assertEquals("agent error", kafkaTemplate.sent.get(1).payload().get("error"));

        // Null prompt / missing role is a no-op
        listener.consumeTask(Map.of("correlationId", "corr-3"));
        assertEquals(2, kafkaTemplate.sent.size());
    }

    @Test
    void controllerValidatesRoleAndPromptAndDispatchesTask() {
        FteHarnessCoordinator coordinator = new FteHarnessCoordinator(null, null, null, null, null) {
            @Override
            public String dispatchTask(AgentFteRole role, String taskPrompt) {
                return "EXEC:" + role.name();
            }
        };
        AgentFteController controller = new AgentFteController(coordinator);

        ResponseEntity<Map<String, String>> ok = controller.executeFteTask(
                "compliance_validation",
                Map.of("prompt", "Check FAPI2")
        );
        assertEquals(HttpStatus.OK, ok.getStatusCode());
        assertEquals("COMPLIANCE_VALIDATION", ok.getBody().get("role"));
        assertEquals("EXEC:COMPLIANCE_VALIDATION", ok.getBody().get("response"));

        ResponseEntity<Map<String, String>> blankPrompt = controller.executeFteTask(
                "compliance_validation",
                Map.of("prompt", "   ")
        );
        assertEquals(HttpStatus.BAD_REQUEST, blankPrompt.getStatusCode());
        assertEquals("Prompt is required", blankPrompt.getBody().get("error"));

        ResponseEntity<Map<String, String>> badRole = controller.executeFteTask(
                "unknown_role",
                Map.of("prompt", "Hello")
        );
        assertEquals(HttpStatus.BAD_REQUEST, badRole.getStatusCode());
        assertTrue(badRole.getBody().get("error").contains("Invalid AgentFteRole"));
    }

    @Test
    void evolutionActivitiesRunSecurityChecksAndUpgradeSkillInMemoryBank() {
        Map<String, AgentFteData> fteStore = new HashMap<>();
        MemoryBank memoryBank = new MemoryBank() {
            @Override
            public void saveMessage(String sessionId, AiMessage message) {}

            @Override
            public List<AiMessage> getHistory(String sessionId) {
                return List.of();
            }

            @Override
            public AgentFteData getFteData(String sessionId) {
                return fteStore.computeIfAbsent(sessionId, ignored -> new AgentFteData());
            }

            @Override
            public void updateFteData(String sessionId, AgentFteData fteData) {
                fteStore.put(sessionId, fteData);
            }
        };

        EvolutionActivitiesImpl activities = new EvolutionActivitiesImpl(memoryBank);
        String security = activities.runSecurityChecks("sess-1", "tdd-skill");
        assertTrue(security.startsWith("SECURITY_CHECKS_PASSED"));

        activities.commitSkillUpgrade("sess-1", "tdd-skill", 5);
        assertEquals(5, memoryBank.getFteData("sess-1").getEmployeeSkills().get("tdd-skill"));
    }

    private record SentRecord(String topic, Map<?, ?> payload) {}

    private static final class RecordingKafkaTemplate extends KafkaTemplate<String, Object> {
        private final List<SentRecord> sent = new ArrayList<>();

        @SuppressWarnings("unchecked")
        RecordingKafkaTemplate() {
            super((ProducerFactory<String, Object>) mock(ProducerFactory.class));
        }

        @Override
        public CompletableFuture<SendResult<String, Object>> send(String topic, Object data) {
            sent.add(new SentRecord(topic, (Map<?, ?>) data));
            return CompletableFuture.completedFuture(null);
        }
    }
}
