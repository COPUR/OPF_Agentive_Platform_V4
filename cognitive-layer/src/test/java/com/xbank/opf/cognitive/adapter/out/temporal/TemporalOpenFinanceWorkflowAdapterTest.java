package com.xbank.opf.cognitive.adapter.out.temporal;

import io.temporal.client.WorkflowClient;
import io.temporal.client.WorkflowOptions;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class TemporalOpenFinanceWorkflowAdapterTest {

    @Test
    void fetchAccountsStartsAccountAccessWorkflowMethod() {
        WorkflowClient workflowClient = mock(WorkflowClient.class);
        AccountAccessWorkflow workflow = mock(AccountAccessWorkflow.class);
        when(workflowClient.newWorkflowStub(eq(AccountAccessWorkflow.class), any(WorkflowOptions.class)))
                .thenReturn(workflow);
        when(workflow.fetchAccountsIntent("userId-1234")).thenReturn("MOCKED_ACCOUNTS");

        TemporalOpenFinanceWorkflowAdapter adapter = new TemporalOpenFinanceWorkflowAdapter(
                workflowClient,
                "OPEN_FINANCE_QUEUE"
        );

        assertEquals("MOCKED_ACCOUNTS", adapter.fetchAccounts("userId-1234"));
    }
}
