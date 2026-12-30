package com.xbank.opf.acl.infrastructure.adapter.in.web;

import com.xbank.opf.acl.application.port.in.ProviderLoanCommand;
import com.xbank.opf.acl.application.port.in.ProviderLoanResult;
import com.xbank.opf.acl.application.port.in.QueryProviderLoanUseCase;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/internal/acl/v4/provider/loans")
public class ProviderLoanAclController {

    private final QueryProviderLoanUseCase queryLoanUseCase;

    public ProviderLoanAclController(QueryProviderLoanUseCase queryLoanUseCase) {
        this.queryLoanUseCase = queryLoanUseCase;
    }

    @GetMapping("/{loanId}")
    public ResponseEntity<ProviderLoanResult> queryLoan(
            @PathVariable String loanId,
            @RequestHeader("x-consent-id") String consentId,
            @RequestHeader("x-tpp-id") String tppId,
            @RequestHeader("x-fapi-interaction-id") String interactionId,
            @RequestHeader("traceparent") String traceId,
            @RequestHeader(name = "x-opf-epoch", defaultValue = "0") long epoch
    ) {
        ProviderLoanResult result = queryLoanUseCase.queryLoan(
                new ProviderLoanCommand(loanId, consentId, tppId, interactionId, traceId, epoch)
        );
        return ResponseEntity.status(AclSliceHttpStatus.from(result.status())).body(result);
    }
}
