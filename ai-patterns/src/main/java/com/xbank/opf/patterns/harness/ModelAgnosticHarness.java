package com.xbank.opf.patterns.harness;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
public class ModelAgnosticHarness {

    private final AiModelClient modelClient;
    private final MemoryBank memoryBank;
    private final AiDataSanitizer dataSanitizer;

    public ModelAgnosticHarness(AiModelClient modelClient, MemoryBank memoryBank) {
        this(modelClient, memoryBank, new AiDataSanitizer());
    }

    @Autowired
    public ModelAgnosticHarness(AiModelClient modelClient, MemoryBank memoryBank, AiDataSanitizer dataSanitizer) {
        this.modelClient = modelClient;
        this.memoryBank = memoryBank;
        this.dataSanitizer = dataSanitizer;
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

        AiMessage aiResponse = modelClient.executeInference(systemPrompt, history, sanitizedPrompt);
        AiMessage sanitizedResponse = new AiMessage(
                aiResponse.getRole(),
                dataSanitizer.sanitize(aiResponse.getContent())
        );

        memoryBank.saveMessage(sessionId, new AiMessage("user", sanitizedPrompt));
        memoryBank.saveMessage(sessionId, sanitizedResponse);

        return sanitizedResponse.getContent();
    }

    private List<AiMessage> sanitizeHistory(List<AiMessage> history) {
        if (history == null) {
            return List.of();
        }

        return history.stream()
                .map(message -> new AiMessage(message.getRole(), dataSanitizer.sanitize(message.getContent())))
                .toList();
    }
}
