package com.xbank.opf.acl.infrastructure.adapter.in.web;

import com.xbank.opf.acl.application.port.in.ProviderAccountQueryCommand;
import com.xbank.opf.acl.application.port.in.ProviderAccountQueryResult;
import com.xbank.opf.acl.application.port.in.ProviderAccountQueryStatus;
import com.xbank.opf.acl.application.port.in.QueryProviderAccountUseCase;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/internal/acl/v4/provider/accounts")
public class ProviderAccountAclController {

    private final QueryProviderAccountUseCase queryProviderAccountUseCase;

    public ProviderAccountAclController(QueryProviderAccountUseCase queryProviderAccountUseCase) {
        this.queryProviderAccountUseCase = queryProviderAccountUseCase;
    }

    @GetMapping("/{accountId}")
    public ResponseEntity<ProviderAccountQueryResult> queryProviderAccount(
            @PathVariable String accountId,
            @RequestHeader("x-consent-id") String consentId,
            @RequestHeader("x-tpp-id") String tppId,
            @RequestHeader("x-fapi-interaction-id") String interactionId,
            @RequestHeader("traceparent") String traceId,
            @RequestHeader(name = "x-opf-epoch", defaultValue = "0") long epoch
    ) {
        ProviderAccountQueryCommand command = new ProviderAccountQueryCommand(
                accountId,
                consentId,
                tppId,
                interactionId,
                traceId,
                epoch
        );
        ProviderAccountQueryResult result = queryProviderAccountUseCase.queryAccount(command);
        return ResponseEntity.status(statusFor(result.status())).body(result);
    }

    private HttpStatus statusFor(ProviderAccountQueryStatus status) {
        return switch (status) {
            case PERMITTED, TECHNICAL_FALLBACK -> HttpStatus.OK;
            case BUSINESS_REJECTED -> HttpStatus.FORBIDDEN;
            case TECHNICAL_UNAVAILABLE -> HttpStatus.SERVICE_UNAVAILABLE;
        };
    }
}
