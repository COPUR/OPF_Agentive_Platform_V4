package com.xbank.opf.acl.infrastructure.adapter.in.web;

import com.xbank.opf.acl.application.port.in.ProviderPaymentCommand;
import com.xbank.opf.acl.application.port.in.ProviderPaymentResult;
import com.xbank.opf.acl.application.port.in.ProviderPaymentStatus;
import com.xbank.opf.acl.application.port.in.SubmitProviderPaymentUseCase;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;

@RestController
@RequestMapping("/internal/acl/v4/provider/payments")
public class ProviderPaymentAclController {

    private final SubmitProviderPaymentUseCase submitProviderPaymentUseCase;

    public ProviderPaymentAclController(SubmitProviderPaymentUseCase submitProviderPaymentUseCase) {
        this.submitProviderPaymentUseCase = submitProviderPaymentUseCase;
    }

    @PostMapping
    public ResponseEntity<ProviderPaymentResult> submitProviderPayment(
            @RequestBody ProviderPaymentRequest request,
            @RequestHeader("x-idempotency-key") String idempotencyKey,
            @RequestHeader("x-consent-id") String consentId,
            @RequestHeader("x-tpp-id") String tppId,
            @RequestHeader("x-fapi-interaction-id") String interactionId,
            @RequestHeader("traceparent") String traceId,
            @RequestHeader(name = "x-opf-epoch", defaultValue = "0") long epoch
    ) {
        ProviderPaymentCommand command = new ProviderPaymentCommand(
                request.paymentId(),
                idempotencyKey,
                request.sourceAccountId(),
                request.destinationIban(),
                request.amount(),
                request.currency(),
                consentId,
                tppId,
                interactionId,
                traceId,
                epoch
        );
        ProviderPaymentResult result = submitProviderPaymentUseCase.submitPayment(command);
        return ResponseEntity.status(statusFor(result.status())).body(result);
    }

    private HttpStatus statusFor(ProviderPaymentStatus status) {
        return switch (status) {
            case SUBMITTED -> HttpStatus.CREATED;
            case BUSINESS_REJECTED -> HttpStatus.UNPROCESSABLE_ENTITY;
            case TECHNICAL_UNAVAILABLE -> HttpStatus.SERVICE_UNAVAILABLE;
        };
    }

    public record ProviderPaymentRequest(
            String paymentId,
            String sourceAccountId,
            String destinationIban,
            BigDecimal amount,
            String currency
    ) {
    }
}
