package com.xbank.opf.patterns.harness;

import com.xbank.opf.patterns.harness.sandwich.ProbabilisticToDeterministicSandwich;
import com.xbank.opf.patterns.harness.semanticcache.DeterministicEmbeddingGenerator;
import com.xbank.opf.patterns.harness.semanticcache.InMemorySemanticCacheStore;
import com.xbank.opf.patterns.harness.semanticcache.InMemorySemanticCacheTelemetry;
import com.xbank.opf.patterns.harness.semanticcache.SemanticCacheDecisionStatus;
import com.xbank.opf.patterns.harness.semanticcache.SemanticCacheGate;
import com.xbank.opf.patterns.harness.semanticcache.SemanticCachePolicy;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.anyList;
import static org.mockito.Mockito.anyString;
import static org.mockito.Mockito.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ModelAgnosticHarnessSemanticCacheTest {

    private AiModelClient modelClient;
    private MemoryBank memoryBank;
    private InMemorySemanticCacheTelemetry telemetry;
    private ModelAgnosticHarness harness;

    @BeforeEach
    void setUp() {
        modelClient = mock(AiModelClient.class);
        memoryBank = mock(MemoryBank.class);
        telemetry = new InMemorySemanticCacheTelemetry();
        SemanticCacheGate semanticCacheGate = new SemanticCacheGate(
                new SemanticCachePolicy(),
                new DeterministicEmbeddingGenerator(),
                new InMemorySemanticCacheStore(),
                telemetry,
                Clock.fixed(Instant.parse("2026-07-06T08:00:00Z"), ZoneOffset.UTC),
                true
        );
        harness = new ModelAgnosticHarness(
                modelClient,
                memoryBank,
                new AiDataSanitizer(),
                new ProbabilisticToDeterministicSandwich(),
                semanticCacheGate
        );
    }

    @Test
    void executeWithMemoryUsesSemanticCacheBeforeModelRoute() {
        String sessionId = "sess-cache";
        String prompt = "Summarize CBUAE Open Finance HLD controls";
        when(memoryBank.getHistory(sessionId)).thenReturn(List.of());
        when(modelClient.executeInference(eq("system"), anyList(), eq(prompt)))
                .thenReturn(new AiMessage("assistant", "Approved HLD control summary"));

        String firstResult = harness.executeWithMemory(sessionId, "system", prompt);
        String secondResult = harness.executeWithMemory(sessionId, "system", prompt);

        assertEquals("Approved HLD control summary", firstResult);
        assertEquals("Approved HLD control summary", secondResult);
        verify(modelClient, times(1)).executeInference(eq("system"), anyList(), eq(prompt));
        assertTrue(telemetry.events().stream().anyMatch(event -> event.status() == SemanticCacheDecisionStatus.MISS));
        assertTrue(telemetry.events().stream().anyMatch(event -> event.status() == SemanticCacheDecisionStatus.STORED));
        assertTrue(telemetry.events().stream().anyMatch(event -> event.status() == SemanticCacheDecisionStatus.HIT));
    }

    @Test
    void executeWithMemoryDoesNotCacheDeterministicFallback() {
        String sessionId = "sess-fallback";
        String prompt = "Summarize CBUAE Open Finance CAB impact";
        when(memoryBank.getHistory(sessionId)).thenReturn(List.of());
        when(modelClient.executeInference(anyString(), anyList(), anyString()))
                .thenReturn(new AiMessage("assistant", "Maybe this design is acceptable"));

        String firstResult = harness.executeWithMemory(sessionId, "system", prompt);
        String secondResult = harness.executeWithMemory(sessionId, "system", prompt);

        assertEquals("DETERMINISTIC_FALLBACK: Model confidence below execution threshold", firstResult);
        assertEquals("DETERMINISTIC_FALLBACK: Model confidence below execution threshold", secondResult);
        verify(modelClient, times(2)).executeInference(eq("system"), anyList(), eq(prompt));
        assertTrue(telemetry.events().stream().anyMatch(event -> event.status() == SemanticCacheDecisionStatus.WRITE_REJECTED));
    }
}
