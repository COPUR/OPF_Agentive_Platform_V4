package com.xbank.opf.cognitive.adapter.out.temporal;

import com.xbank.opf.cognitive.domain.port.out.OpenFinanceWorkflowPort;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

@Component
@Profile("local")
public class LocalOpenFinanceWorkflowAdapter implements OpenFinanceWorkflowPort {

    @Override
    public String fetchAccounts(String userId) {
        return "mocked-account-data-for-" + userId;
    }
}
