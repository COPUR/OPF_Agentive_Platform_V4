package com.xbank.opf.cognitive.adapter.out.temporal;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class LocalWorkflowAdapterTest {

    @Test
    void localAccountWorkflowAndAdapterReturnDeterministicAccountData() {
        assertEquals(
                "mocked-account-data-for-user-1",
                new AccountAccessWorkflowImpl().fetchAccountsIntent("user-1")
        );
        assertEquals(
                "mocked-account-data-for-user-1",
                new LocalOpenFinanceWorkflowAdapter().fetchAccounts("user-1")
        );
    }
}
