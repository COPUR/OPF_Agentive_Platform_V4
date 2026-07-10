package com.xbank.opf.cognitive.adapter.out.llm;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class LocalLlmClientTest {

    private final LocalLlmClient client = new LocalLlmClient();

    @Test
    void parsesRequirementsIntoDeterministicLocalTask() {
        var tasks = client.parseRequirementsToTasks("Build account access slice");

        assertEquals(1, tasks.size());
        assertEquals("local-task-1", tasks.get(0).taskId());
        assertEquals("Build account access slice", tasks.get(0).isolatedPrompt());
        assertEquals("local", tasks.get(0).contextParameters().get("adapter"));
    }

    @Test
    void executesTaskWithoutRemoteModelDependency() {
        var task = client.parseRequirementsToTasks("Build account access slice").get(0);

        assertEquals("LOCAL_LLM_RESULT:local-task-1", client.executeTask(task));
    }
}
