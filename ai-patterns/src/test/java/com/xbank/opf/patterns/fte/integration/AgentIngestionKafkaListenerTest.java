package com.xbank.opf.patterns.fte.integration;

import com.xbank.opf.patterns.fte.AgentFteRole;
import com.xbank.opf.patterns.fte.FteHarnessCoordinator;
import com.xbank.opf.patterns.fte.integration.adapter.in.AgentIngestionKafkaListener;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AgentIngestionKafkaListenerTest {

    private FakeHarnessCoordinator fakeHarnessCoordinator;
    private AgentIngestionKafkaListener kafkaListener;

    @BeforeEach
    void setUp() {
        fakeHarnessCoordinator = new FakeHarnessCoordinator();
        kafkaListener = new AgentIngestionKafkaListener(fakeHarnessCoordinator);
    }

    @Test
    void testConsumeOpenFinanceEvent_Success() {
        String mockEvent = "{\"type\":\"ConsentCreated\", \"tppId\":\"tpp_123\"}";
        
        kafkaListener.consumeOpenFinanceEvent(mockEvent);

        assertEquals(1, fakeHarnessCoordinator.dispatchCount);
        assertEquals(AgentFteRole.AUTONOMOUS_INGESTION, fakeHarnessCoordinator.lastRole);
        assertTrue(fakeHarnessCoordinator.lastPrompt.contains(mockEvent));
    }

    @Test
    void testConsumeOpenFinanceEvent_ExceptionHandled() {
        String mockEvent = "{\"type\":\"ConsentCreated\"}";
        fakeHarnessCoordinator.shouldThrow = true;

        // Should not throw exception out of the listener, just log it
        kafkaListener.consumeOpenFinanceEvent(mockEvent);

        assertEquals(1, fakeHarnessCoordinator.dispatchCount);
    }

    @Test
    void testConsumeOpenFinanceEvent_SanitizesSensitivePayloadBeforeDispatch() {
        String event = """
                {"type":"PaymentCreated","sourceAccount":"9934123","emiratesId":"784-1234-5678901-2","email":"ali@example.com","amount":1000.00}
                """;

        kafkaListener.consumeOpenFinanceEvent(event);

        assertEquals(1, fakeHarnessCoordinator.dispatchCount);
        assertFalse(fakeHarnessCoordinator.lastPrompt.contains("9934123"));
        assertFalse(fakeHarnessCoordinator.lastPrompt.contains("784-1234-5678901-2"));
        assertFalse(fakeHarnessCoordinator.lastPrompt.contains("ali@example.com"));
        assertFalse(fakeHarnessCoordinator.lastPrompt.contains("1000.00"));
        assertTrue(fakeHarnessCoordinator.lastPrompt.contains("[ACCOUNT_TOKEN]"));
        assertTrue(fakeHarnessCoordinator.lastPrompt.contains("[EID_TOKEN]"));
        assertTrue(fakeHarnessCoordinator.lastPrompt.contains("[EMAIL_TOKEN]"));
        assertTrue(fakeHarnessCoordinator.lastPrompt.contains("[AMOUNT_TOKEN]"));
    }

    // Manual Fake to replace Mockito
    private static class FakeHarnessCoordinator extends FteHarnessCoordinator {
        int dispatchCount = 0;
        AgentFteRole lastRole;
        String lastPrompt;
        boolean shouldThrow = false;

        public FakeHarnessCoordinator() {
            super(null, null, null, null, null);
        }

        @Override
        public String dispatchTask(AgentFteRole role, String taskPrompt) {
            dispatchCount++;
            lastRole = role;
            lastPrompt = taskPrompt;
            if (shouldThrow) {
                throw new RuntimeException("API failure");
            }
            return "Agent Response: Consented successfully";
        }
    }
}
