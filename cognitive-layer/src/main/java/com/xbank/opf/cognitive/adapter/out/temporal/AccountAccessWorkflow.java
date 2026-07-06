package com.xbank.opf.cognitive.adapter.out.temporal;

import io.temporal.workflow.WorkflowInterface;
import io.temporal.workflow.WorkflowMethod;

@WorkflowInterface
public interface AccountAccessWorkflow {

    @WorkflowMethod
    String fetchAccountsIntent(String userId);
}
