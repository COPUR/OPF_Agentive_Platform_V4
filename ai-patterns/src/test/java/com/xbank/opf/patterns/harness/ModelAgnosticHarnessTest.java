package com.xbank.opf.patterns.harness;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.*;

class ModelAgnosticHarnessTest {

    private AiModelClient mockClient;
    private MemoryBank mockMemoryBank;
    private ModelAgnosticHarness harness;

    @BeforeEach
    void setUp() {
        mockClient = mock(AiModelClient.class);
        mockMemoryBank = mock(MemoryBank.class);
        harness = new ModelAgnosticHarness(mockClient, mockMemoryBank);
    }

    @Test
    void executeWithMemory_savesBothUserAndAiMessage() {
        String sessionId = "sess-123";
        String systemPrompt = "You are a helpful assistant.";
        String userPrompt = "Hello!";
        
        AiMessage fakeHistoryMessage = new AiMessage("user", "old history");
        when(mockMemoryBank.getHistory(sessionId)).thenReturn(List.of(fakeHistoryMessage));
        
        AiMessage mockAiResponse = new AiMessage("assistant", "Hi there!");
        when(mockClient.executeInference(eq(systemPrompt), anyList(), eq(userPrompt)))
            .thenReturn(mockAiResponse);

        String result = harness.executeWithMemory(sessionId, systemPrompt, userPrompt);

        assertEquals("Hi there!", result);

        ArgumentCaptor<AiMessage> messageCaptor = ArgumentCaptor.forClass(AiMessage.class);
        verify(mockMemoryBank, times(2)).saveMessage(eq(sessionId), messageCaptor.capture());

        List<AiMessage> savedMessages = messageCaptor.getAllValues();
        assertEquals("user", savedMessages.get(0).getRole());
        assertEquals("Hello!", savedMessages.get(0).getContent());
        
        assertEquals("assistant", savedMessages.get(1).getRole());
        assertEquals("Hi there!", savedMessages.get(1).getContent());
    }

    @Test
    void executeWithMemory_sanitizesPromptHistoryAndResponse() {
        String sessionId = "sess-456";
        String systemPrompt = "You are a compliance agent.";
        String rawPrompt = "Transfer 1000 AED from account 9934123 for EID 784-1234-5678901-2 and ali@example.com";

        when(mockMemoryBank.getHistory(sessionId))
                .thenReturn(List.of(new AiMessage("user", "Previous account 1122334")));
        when(mockClient.executeInference(eq(systemPrompt), anyList(), anyString()))
                .thenReturn(new AiMessage("assistant", "Approved for account 7788990"));

        String result = harness.executeWithMemory(sessionId, systemPrompt, rawPrompt);

        ArgumentCaptor<String> promptCaptor = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<List<AiMessage>> historyCaptor = ArgumentCaptor.forClass(List.class);
        verify(mockClient).executeInference(eq(systemPrompt), historyCaptor.capture(), promptCaptor.capture());

        assertFalse(promptCaptor.getValue().contains("9934123"));
        assertFalse(promptCaptor.getValue().contains("784-1234-5678901-2"));
        assertFalse(promptCaptor.getValue().contains("ali@example.com"));
        assertTrue(promptCaptor.getValue().contains("[ACCOUNT_TOKEN]"));
        assertTrue(promptCaptor.getValue().contains("[EID_TOKEN]"));
        assertTrue(promptCaptor.getValue().contains("[EMAIL_TOKEN]"));
        assertFalse(historyCaptor.getValue().get(0).getContent().contains("1122334"));
        assertFalse(result.contains("7788990"));

        ArgumentCaptor<AiMessage> savedMessageCaptor = ArgumentCaptor.forClass(AiMessage.class);
        verify(mockMemoryBank, times(2)).saveMessage(eq(sessionId), savedMessageCaptor.capture());
        assertFalse(savedMessageCaptor.getAllValues().get(0).getContent().contains("9934123"));
        assertFalse(savedMessageCaptor.getAllValues().get(1).getContent().contains("7788990"));
    }

    @Test
    void executeWithMemory_requiresHitlWhenModelReturnsBlankOutput() {
        String sessionId = "sess-hitl";
        when(mockMemoryBank.getHistory(sessionId)).thenReturn(List.of());
        when(mockClient.executeInference(anyString(), anyList(), anyString()))
                .thenReturn(new AiMessage("assistant", " "));

        String result = harness.executeWithMemory(sessionId, "system", "Approve payment release");

        assertTrue(result.startsWith("SYSTEM_ALERT: Deterministic sandwich gate requires HITL"));

        ArgumentCaptor<AiMessage> savedMessageCaptor = ArgumentCaptor.forClass(AiMessage.class);
        verify(mockMemoryBank, times(2)).saveMessage(eq(sessionId), savedMessageCaptor.capture());
        assertTrue(savedMessageCaptor.getAllValues().get(1).getContent().contains("HITL"));
    }

    @Test
    void executeWithMemory_degradesUncertainModelOutputToDeterministicFallback() {
        String sessionId = "sess-fallback";
        when(mockMemoryBank.getHistory(sessionId)).thenReturn(List.of());
        when(mockClient.executeInference(anyString(), anyList(), anyString()))
                .thenReturn(new AiMessage("assistant", "Maybe this design is acceptable"));

        String result = harness.executeWithMemory(sessionId, "system", "Create HLD summary");

        assertEquals("DETERMINISTIC_FALLBACK: Model confidence below execution threshold", result);
    }
}
