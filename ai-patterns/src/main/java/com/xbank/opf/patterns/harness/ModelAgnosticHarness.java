package com.xbank.opf.patterns.harness;

import com.xbank.opf.patterns.harness.sandwich.DeterministicSandwichDecision;
import com.xbank.opf.patterns.harness.sandwich.ProbabilisticSignal;
import com.xbank.opf.patterns.harness.sandwich.ProbabilisticToDeterministicSandwich;
import com.xbank.opf.patterns.harness.sandwich.SandwichDecisionStatus;
import com.xbank.opf.patterns.harness.semanticcache.SemanticCacheDecision;
import com.xbank.opf.patterns.harness.semanticcache.SemanticCacheGate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.Locale;

@Service
public class ModelAgnosticHarness {

    private final AiModelClient modelClient;
    private final MemoryBank memoryBank;
    private final AiDataSanitizer dataSanitizer;
    private final ProbabilisticToDeterministicSandwich sandwichAnalyzer;
    private final SemanticCacheGate semanticCacheGate;
    private final ConcurrentMap<String, ModelTokenUsage> sessionTokenUsages = new ConcurrentHashMap<>();
    private final ThreadLocal<ModelTokenUsage> lastInvocationTokenUsage = new ThreadLocal<>();

    public ModelAgnosticHarness(AiModelClient modelClient, MemoryBank memoryBank) {
        this(modelClient, memoryBank, new AiDataSanitizer(), new ProbabilisticToDeterministicSandwich(), SemanticCacheGate.disabled());
    }

    public ModelAgnosticHarness(AiModelClient modelClient, MemoryBank memoryBank, AiDataSanitizer dataSanitizer) {
        this(modelClient, memoryBank, dataSanitizer, new ProbabilisticToDeterministicSandwich(), SemanticCacheGate.disabled());
    }

    public ModelAgnosticHarness(
            AiModelClient modelClient,
            MemoryBank memoryBank,
            AiDataSanitizer dataSanitizer,
            ProbabilisticToDeterministicSandwich sandwichAnalyzer
    ) {
        this(modelClient, memoryBank, dataSanitizer, sandwichAnalyzer, SemanticCacheGate.disabled());
    }

    @Autowired
    public ModelAgnosticHarness(
            AiModelClient modelClient,
            MemoryBank memoryBank,
            AiDataSanitizer dataSanitizer,
            ProbabilisticToDeterministicSandwich sandwichAnalyzer,
            SemanticCacheGate semanticCacheGate
    ) {
        this.modelClient = modelClient;
        this.memoryBank = memoryBank;
        this.dataSanitizer = dataSanitizer;
        this.sandwichAnalyzer = sandwichAnalyzer;
        this.semanticCacheGate = semanticCacheGate;
    }

    /**
     * Executes a prompt with memory context, persisting both the user prompt and the AI's response.
     * @param sessionId Session ID to scope memory.
     * @param systemPrompt System instructions.
     * @param prompt The new user input.
     * @return The AI's generated response content.
     */
    public String executeWithMemory(String sessionId, String systemPrompt, String prompt) {
        List<AiMessage> history = sanitizeHistory(memoryBank.getHistory(sessionId));
        String sanitizedPrompt = dataSanitizer.sanitize(prompt);

        SemanticCacheDecision cacheDecision = semanticCacheGate.lookup(sessionId, systemPrompt, sanitizedPrompt);
        if (cacheDecision.hit()) {
            lastInvocationTokenUsage.set(ModelTokenUsage.zero());
            AiMessage cachedResponse = cacheDecision.response().orElseThrow();
            memoryBank.saveMessage(sessionId, new AiMessage("user", sanitizedPrompt));
            memoryBank.saveMessage(sessionId, cachedResponse);
            return cachedResponse.getContent();
        }

        AiMessage aiResponse = modelClient.executeInference(systemPrompt, history, sanitizedPrompt);
        ModelTokenUsage observedUsage = aiResponse.getTokenUsage() != null
                ? aiResponse.getTokenUsage()
                : ModelTokenUsage.estimatedFromTexts(systemPrompt, history, sanitizedPrompt, aiResponse.getContent());
        sessionTokenUsages.merge(sessionId, observedUsage, ModelTokenUsage::add);
        lastInvocationTokenUsage.set(observedUsage);
        AiMessage sanitizedResponse = new AiMessage(
                aiResponse.getRole(),
                dataSanitizer.sanitize(aiResponse.getContent())
        );
        DeterministicSandwichDecision decision = sandwichAnalyzer.decide(toProbabilisticSignal(sanitizedPrompt, sanitizedResponse));
        AiMessage deterministicResponse = new AiMessage(
                sanitizedResponse.getRole(),
                toDeterministicResponse(decision, sanitizedResponse.getContent())
        );

        memoryBank.saveMessage(sessionId, new AiMessage("user", sanitizedPrompt));
        memoryBank.saveMessage(sessionId, deterministicResponse);
        semanticCacheGate.storeApprovedResponse(sessionId, systemPrompt, sanitizedPrompt, deterministicResponse);

        return deterministicResponse.getContent();
    }

    private List<AiMessage> sanitizeHistory(List<AiMessage> history) {
        if (history == null) {
            return List.of();
        }

        return history.stream()
                .map(message -> new AiMessage(message.getRole(), dataSanitizer.sanitize(message.getContent())))
                .toList();
    }

    private ProbabilisticSignal toProbabilisticSignal(String sanitizedPrompt, AiMessage sanitizedResponse) {
        String response = sanitizedResponse.getContent();
        boolean schemaValid = response != null && !response.isBlank();
        return new ProbabilisticSignal(
                "model-agnostic-harness",
                inferConfidence(response),
                schemaValid,
                true,
                true,
                true,
                isSideEffectIntent(sanitizedPrompt)
        );
    }

    private String toDeterministicResponse(DeterministicSandwichDecision decision, String acceptedContent) {
        if (decision.status() == SandwichDecisionStatus.ACCEPTED) {
            return acceptedContent;
        }
        if (decision.status() == SandwichDecisionStatus.DEGRADED_TO_DETERMINISTIC_RULE) {
            return "DETERMINISTIC_FALLBACK: " + decision.reason();
        }
        return "SYSTEM_ALERT: Deterministic sandwich gate requires HITL: " + decision.reason();
    }

    private double inferConfidence(String response) {
        if (response == null || response.isBlank()) {
            return 0.0;
        }
        String normalized = response.toLowerCase(Locale.ROOT);
        if (normalized.contains("maybe") || normalized.contains("not sure") || normalized.contains("unknown")) {
            return 0.60;
        }
        return 0.92;
    }

    private boolean isSideEffectIntent(String prompt) {
        if (prompt == null) {
            return false;
        }
        String normalized = prompt.toLowerCase(Locale.ROOT);
        return normalized.contains("transfer")
                || normalized.contains("payment")
                || normalized.contains("deploy")
                || normalized.contains("provision")
                || normalized.contains("approve")
                || normalized.contains("write")
                || normalized.contains("publish");
    }

    public ModelTokenUsage getSessionTokenUsage(String sessionId) {
        return sessionTokenUsages.getOrDefault(sessionId, ModelTokenUsage.zero());
    }

    public ModelTokenUsage consumeLastInvocationTokenUsage() {
        ModelTokenUsage usage = lastInvocationTokenUsage.get();
        lastInvocationTokenUsage.remove();
        return usage == null ? ModelTokenUsage.zero() : usage;
    }
}
