package com.xbank.opf.acl.infrastructure.adapter.in.web;

import com.xbank.opf.acl.application.port.in.ProviderEntitlementCommand;
import com.xbank.opf.acl.application.port.in.ProviderEntitlementResult;
import com.xbank.opf.acl.application.port.in.QueryProviderEntitlementUseCase;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/internal/acl/v4/provider/entitlements")
public class ProviderEntitlementAclController {

    private final QueryProviderEntitlementUseCase queryEntitlementUseCase;

    public ProviderEntitlementAclController(QueryProviderEntitlementUseCase queryEntitlementUseCase) {
        this.queryEntitlementUseCase = queryEntitlementUseCase;
    }

    @GetMapping("/{subjectId}")
    public ResponseEntity<ProviderEntitlementResult> queryEntitlement(
            @PathVariable String subjectId,
            @RequestHeader("x-consent-id") String consentId,
            @RequestHeader("x-tpp-id") String tppId,
            @RequestHeader("x-fapi-interaction-id") String interactionId,
            @RequestHeader("traceparent") String traceId,
            @RequestHeader(name = "x-opf-epoch", defaultValue = "0") long epoch
    ) {
        ProviderEntitlementResult result = queryEntitlementUseCase.queryEntitlement(
                new ProviderEntitlementCommand(subjectId, consentId, tppId, interactionId, traceId, epoch)
        );
        return ResponseEntity.status(AclSliceHttpStatus.from(result.status())).body(result);
    }
}
