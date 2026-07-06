package com.xbank.opf.cognitive.adapter.out.llm;

import com.xbank.opf.cognitive.domain.StructuredTask;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;

@Component
@Profile("local")
public class LocalLlmClient implements LlmClient {

    @Override
    public List<StructuredTask> parseRequirementsToTasks(String rawPrdContent) {
        return List.of(new StructuredTask(
                "local-task-1",
                "Parse requirement locally",
                rawPrdContent,
                Map.of("adapter", "local"),
                1
        ));
    }

    @Override
    public String executeTask(StructuredTask task) {
        return "LOCAL_LLM_RESULT:" + task.taskId();
    }
}
