package com.xbank.opf.cognitive.adapter.out.temporal;

public class AccountAccessWorkflowImpl implements AccountAccessWorkflow {

    @Override
    public String fetchAccountsIntent(String userId) {
        return "mocked-account-data-for-" + userId;
    }
}
