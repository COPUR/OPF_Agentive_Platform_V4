package com.xbank.opf.patterns.harness.semanticcache;

import com.xbank.opf.patterns.harness.AiMessage;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SemanticCacheGateTest {

    private static final Instant NOW = Instant.parse("2026-07-06T08:00:00Z");

    private final SemanticCachePolicy policy = new SemanticCachePolicy();
    private final DeterministicEmbeddingGenerator embeddingGenerator = new DeterministicEmbeddingGenerator();
    private final InMemorySemanticCacheStore cacheStore = new InMemorySemanticCacheStore();
    private final InMemorySemanticCacheTelemetry telemetry = new InMemorySemanticCacheTelemetry();
    private final SemanticCacheGate gate = new SemanticCacheGate(
            policy,
            embeddingGenerator,
            cacheStore,
            telemetry,
            Clock.fixed(NOW, ZoneOffset.UTC),
            true
    );

    @Test
    void lookupReturnsHitOnlyWhenEntryIsFreshAndSimilarEnough() {
        String prompt = "Summarize CBUAE Open Finance HLD controls";
        gate.storeApprovedResponse("session-a", "system", prompt, new AiMessage("assistant", "Approved HLD control summary"));

        SemanticCacheDecision decision = gate.lookup("session-a", "system", prompt);

        assertEquals(SemanticCacheDecisionStatus.HIT, decision.status());
        assertEquals("Approved HLD control summary", decision.response().orElseThrow().getContent());
        assertTrue(telemetry.events().stream().anyMatch(event -> event.status() == SemanticCacheDecisionStatus.HIT));
    }

    @Test
    void lookupRejectsExpiredEntryAndRecordsStaleTelemetry() {
        String prompt = "Summarize CBUAE Open Finance LLD controls";
        SemanticCacheAdmission admission = policy.evaluate("session-a", "system", prompt);
        double[] embedding = embeddingGenerator.embed(admission.key().normalizedIntent());
        cacheStore.save(new SemanticCacheEntry(
                admission.key(),
                "assistant",
                "Expired answer",
                embedding,
                NOW.minus(Duration.ofHours(2)),
                NOW.minus(Duration.ofMinutes(1)),
                "trace-old"
        ));

        SemanticCacheDecision decision = gate.lookup("session-a", "system", prompt);

        assertEquals(SemanticCacheDecisionStatus.STALE, decision.status());
        assertFalse(decision.response().isPresent());
        assertTrue(telemetry.events().stream().anyMatch(event -> event.status() == SemanticCacheDecisionStatus.STALE));
    }

    @Test
    void policyBypassesSideEffectIntentsBeforeModelRouting() {
        SemanticCacheDecision decision = gate.lookup("session-a", "system", "Approve payment release for today");

        assertEquals(SemanticCacheDecisionStatus.PRIVACY_BLOCKED, decision.status());
        assertTrue(decision.reason().contains("side-effect"));
        assertTrue(telemetry.events().stream().anyMatch(event -> event.status() == SemanticCacheDecisionStatus.PRIVACY_BLOCKED));
    }

    @Test
    void policyScopesRegulatedPromptsToSessionPartition() {
        String prompt = "Explain account [ACCOUNT_TOKEN] access under CBUAE consent rules";
        gate.storeApprovedResponse("session-a", "system", prompt, new AiMessage("assistant", "Session scoped answer"));

        SemanticCacheDecision sameSession = gate.lookup("session-a", "system", prompt);
        SemanticCacheDecision otherSession = gate.lookup("session-b", "system", prompt);

        assertEquals(SemanticCacheDecisionStatus.HIT, sameSession.status());
        assertEquals(SemanticCacheDecisionStatus.MISS, otherSession.status());
    }

    @Test
    void writeBackRejectsFallbackAndHitlResponses() {
        String prompt = "Summarize CBUAE Open Finance CAB impact";

        gate.storeApprovedResponse("session-a", "system", prompt,
                new AiMessage("assistant", "DETERMINISTIC_FALLBACK: Model confidence below execution threshold"));
        gate.storeApprovedResponse("session-a", "system", prompt,
                new AiMessage("assistant", "SYSTEM_ALERT: Deterministic sandwich gate requires HITL"));

        SemanticCacheDecision decision = gate.lookup("session-a", "system", prompt);

        assertEquals(SemanticCacheDecisionStatus.MISS, decision.status());
        long rejectedWrites = telemetry.events().stream()
                .filter(event -> event.status() == SemanticCacheDecisionStatus.WRITE_REJECTED)
                .count();
        assertEquals(2, rejectedWrites);
    }
}
