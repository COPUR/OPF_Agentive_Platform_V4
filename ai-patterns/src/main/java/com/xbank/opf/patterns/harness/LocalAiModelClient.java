package com.xbank.opf.patterns.harness;

import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
@Profile("local")
public class LocalAiModelClient implements AiModelClient {

    @Override
    public AiMessage executeInference(String systemPrompt, List<AiMessage> history, String newPrompt) {
        String responseContent = "LOCAL_AI_RESPONSE:" + newPrompt;
        ModelTokenUsage measured = ModelTokenUsage.estimatedFromTexts(systemPrompt, history, newPrompt, responseContent);
        return new AiMessage("assistant", responseContent, measured);
    }
}
