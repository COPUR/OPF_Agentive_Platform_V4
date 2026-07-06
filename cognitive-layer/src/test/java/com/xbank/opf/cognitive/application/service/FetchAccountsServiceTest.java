package com.xbank.opf.cognitive.application.service;

import com.xbank.opf.cognitive.domain.port.out.OpenFinanceWorkflowPort;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class FetchAccountsServiceTest {

    @Test
    void fetchAccountsRoutesAuthenticatedRequestToWorkflowPort() {
        CapturingWorkflowPort workflowPort = new CapturingWorkflowPort();
        FetchAccountsService service = new FetchAccountsService(workflowPort);

        String result = service.fetchAccounts("Bearer token");

        assertEquals("accounts-for-userId-1234", result);
        assertEquals("userId-1234", workflowPort.lastUserId);
    }

    @Test
    void fetchAccountsUsesAnonymousUserWhenAuthorizationIsMissing() {
        CapturingWorkflowPort workflowPort = new CapturingWorkflowPort();
        FetchAccountsService service = new FetchAccountsService(workflowPort);

        String result = service.fetchAccounts(null);

        assertEquals("accounts-for-anonymous-user", result);
        assertEquals("anonymous-user", workflowPort.lastUserId);
    }

    private static class CapturingWorkflowPort implements OpenFinanceWorkflowPort {
        private String lastUserId;

        @Override
        public String fetchAccounts(String userId) {
            this.lastUserId = userId;
            return "accounts-for-" + userId;
        }
    }
}
