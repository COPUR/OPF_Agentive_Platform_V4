package com.xbank.opf.cognitive.adapter.out.temporal;

import com.xbank.opf.cognitive.domain.port.out.OpenFinanceWorkflowPort;
import io.temporal.client.WorkflowClient;
import io.temporal.client.WorkflowOptions;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import java.util.UUID;

@Component
@Profile("!local")
public class TemporalOpenFinanceWorkflowAdapter implements OpenFinanceWorkflowPort {

    private final WorkflowClient workflowClient;
    private final String taskQueue;

    public TemporalOpenFinanceWorkflowAdapter(
            WorkflowClient workflowClient,
            @Value("${opf.temporal.task-queues.open-finance:OPEN_FINANCE_QUEUE}") String taskQueue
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
