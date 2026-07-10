package com.xbank.opf.cognitive.adapter.out.temporal;

import com.xbank.opf.cognitive.adapter.out.llm.LlmClient;
import com.xbank.opf.cognitive.application.HarnessOrchestrator;
import com.xbank.opf.cognitive.domain.RequirementDocument;
import com.xbank.opf.cognitive.domain.StructuredTask;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

class AgentExecutionActivityImplTest {

    @Test
    void delegatesRequirementParsingToHarnessAndTaskExecutionToLlmClient() {
        StructuredTask task = new StructuredTask("task-1", "Implement ACL", "prompt", Map.of(), 1);
        LlmClient llmClient = new LlmClient() {
            @Override
            public List<StructuredTask> parseRequirementsToTasks(String rawPrdContent) {
                return List.of(task);
            }

            @Override
            public String executeTask(StructuredTask task) {
                return "executed-" + task.taskId();
            }
        };
        AgentExecutionActivityImpl activity = new AgentExecutionActivityImpl(
                new HarnessOrchestrator(llmClient),
                llmClient
        );

        var tasks = activity.parseRequirements(new RequirementDocument("REQ-1", "Need OPF ACL", "jira"));
        var result = activity.executeIsolatedTask(task);

        assertEquals(List.of(task), tasks);
        assertEquals("executed-task-1", result);
    }
}
