package com.xbank.opf.cognitive.application.service;

import com.xbank.opf.cognitive.domain.port.in.FetchAccountsUseCase;
import com.xbank.opf.cognitive.domain.port.out.OpenFinanceWorkflowPort;
import org.springframework.stereotype.Service;

@Service
public class FetchAccountsService implements FetchAccountsUseCase {

    private final OpenFinanceWorkflowPort workflowPort;

    public FetchAccountsService(OpenFinanceWorkflowPort workflowPort) {
        this.workflowPort = workflowPort;
    }

    @Override
    public String fetchAccounts(String authorizationHeader) {
        return workflowPort.fetchAccounts(resolveUserId(authorizationHeader));
    }

    private String resolveUserId(String authorizationHeader) {
        if (authorizationHeader == null || authorizationHeader.isBlank()) {
            return "anonymous-user";
        }
        return "userId-1234";
    }
}
