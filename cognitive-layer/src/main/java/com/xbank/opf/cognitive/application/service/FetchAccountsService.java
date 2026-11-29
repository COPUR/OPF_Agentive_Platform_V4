package com.xbank.opf.cognitive.application.service;

import com.xbank.opf.cognitive.domain.port.in.FetchAccountsUseCase;
import com.xbank.opf.cognitive.domain.port.out.OpenFinanceWorkflowPort;
import com.xbank.opf.cognitive.domain.port.out.PrincipalResolverPort;
import org.springframework.stereotype.Service;

import java.util.Objects;

@Service
public class FetchAccountsService implements FetchAccountsUseCase {

    private final OpenFinanceWorkflowPort workflowPort;
    private final PrincipalResolverPort principalResolverPort;

    public FetchAccountsService(
            OpenFinanceWorkflowPort workflowPort,
            PrincipalResolverPort principalResolverPort
    ) {
        this.workflowPort = Objects.requireNonNull(workflowPort, "workflowPort is required");
        this.principalResolverPort = Objects.requireNonNull(principalResolverPort, "principalResolverPort is required");
    }

    @Override
    public String fetchAccounts(String authorizationHeader) {
        String verifiedPrincipal = principalResolverPort.resolvePrincipal(authorizationHeader);
        return workflowPort.fetchAccounts(verifiedPrincipal);
    }
}
