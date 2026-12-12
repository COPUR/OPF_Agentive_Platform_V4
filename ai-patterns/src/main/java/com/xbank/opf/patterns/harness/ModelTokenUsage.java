package com.xbank.opf.patterns.harness;

import java.util.List;

/**
 * Immutable per-execution or cumulative model token usage record for Agent-FTE observability.
 */
public record ModelTokenUsage(
        int promptTokens,
        int completionTokens,
        int totalTokens,
        String source
) {
    public ModelTokenUsage {
        if (promptTokens < 0 || completionTokens < 0 || totalTokens != promptTokens + completionTokens) {
            throw new IllegalArgumentException("Token counts must be non-negative and totalTokens must equal promptTokens + completionTokens");
        }
        if (source == null || source.isBlank()) {
            throw new IllegalArgumentException("source is required");
        }
    }

    public static ModelTokenUsage zero() {
        return new ModelTokenUsage(0, 0, 0, "NONE");
    }

    public static ModelTokenUsage estimatedFromTexts(
            String systemPrompt,
            List<AiMessage> history,
            String userPrompt,
            String responseContent
    ) {
        int prompt = countTokens(systemPrompt) + countTokens(userPrompt);
        if (history != null) {
            for (AiMessage message : history) {
                if (message != null) {
                    prompt += countTokens(message.getContent());
                }
            }
        }
        int completion = countTokens(responseContent);
        return new ModelTokenUsage(prompt, completion, prompt + completion, "MEASURED_ESTIMATE");
    }

    public static int countTokens(String text) {
        if (text == null || text.isBlank()) {
            return 0;
        }
        String[] parts = text.trim().split("\\s+");
        return Math.max(1, parts.length);
    }

    public ModelTokenUsage add(ModelTokenUsage increment) {
        if (increment == null) {
            return this;
        }
        String mergedSource = "NONE".equals(this.source) ? increment.source() : this.source;
        return new ModelTokenUsage(
                this.promptTokens + increment.promptTokens(),
                this.completionTokens + increment.completionTokens(),
                this.totalTokens + increment.totalTokens(),
                mergedSource
        );
    }
}
