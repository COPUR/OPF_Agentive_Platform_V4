package com.xbank.opf.cognitive.adapter.out.temporal;

import com.xbank.opf.cognitive.domain.port.out.OpenFinanceWorkflowPort;
import com.xbank.opf.cognitive.infrastructure.config.CognitiveModuleProperties;
import io.temporal.client.WorkflowClient;
import io.temporal.client.WorkflowOptions;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import java.util.UUID;

@Component
@Profile("!local")
public class TemporalOpenFinanceWorkflowAdapter implements OpenFinanceWorkflowPort {

    private final WorkflowClient workflowClient;
    private final String taskQueue;

    @Autowired
    public TemporalOpenFinanceWorkflowAdapter(
            WorkflowClient workflowClient,
            CognitiveModuleProperties properties
    ) {
        this(workflowClient, properties.getTemporal().getTaskQueues().getOpenFinance());
    }

    public TemporalOpenFinanceWorkflowAdapter(
            WorkflowClient workflowClient,
            String taskQueue
    ) {
        this.workflowClient = workflowClient;
        this.taskQueue = taskQueue;
    }

    @Override
    public String fetchAccounts(String userId) {
        AccountAccessWorkflow workflow = workflowClient.newWorkflowStub(
                AccountAccessWorkflow.class,
                WorkflowOptions.newBuilder()
                        .setTaskQueue(taskQueue)
                        .setWorkflowId("accounts-fetch-" + UUID.randomUUID())
                        .build()
        );
        return workflow.fetchAccountsIntent(userId);
    }
}
