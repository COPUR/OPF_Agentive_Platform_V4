package com.xbank.opf.cognitive.adapter.in.web;

import com.xbank.opf.cognitive.domain.port.in.FetchAccountsUseCase;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@RequestMapping("/open-banking/v3.1")
public class OpenFinanceController {

    private final FetchAccountsUseCase fetchAccountsUseCase;

    public OpenFinanceController(FetchAccountsUseCase fetchAccountsUseCase) {
        this.fetchAccountsUseCase = fetchAccountsUseCase;
    }

    @GetMapping("/aisp/accounts")
    public Map<String, Object> getAccounts(@RequestHeader(value="Authorization", required=false) String authHeader) {
        String workflowResponse = fetchAccountsUseCase.fetchAccounts(authHeader);

        return Map.of(
                "Data", Map.of("Account", workflowResponse),
                "Links", Map.of("Self", "/open-banking/v3.1/aisp/accounts"),
                "Meta", Map.of("TotalPages", 1)
        );
    }
}
