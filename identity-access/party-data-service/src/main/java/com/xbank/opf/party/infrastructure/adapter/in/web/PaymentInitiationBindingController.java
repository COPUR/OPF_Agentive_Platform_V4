package com.xbank.opf.party.infrastructure.adapter.in.web;

import com.xbank.opf.party.application.port.in.BindPaymentInitiationConsentUseCase;
import com.xbank.opf.party.domain.model.PaymentConsentBindingException;
import com.xbank.opf.party.domain.model.PaymentInitiationBindingRequest;
import com.xbank.opf.party.domain.model.PaymentInitiationReceipt;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Open Finance PISP single-use payment initiation consent binding and replay protection controller (OPF-87).
 */
@RestController
@RequestMapping("/open-banking/v3.1/pisp/consents")
public class PaymentInitiationBindingController {

    private static final String INTERACTION_HEADER = "X-FAPI-Interaction-ID";

    private final BindPaymentInitiationConsentUseCase useCase;

    public PaymentInitiationBindingController(BindPaymentInitiationConsentUseCase useCase) {
        this.useCase = useCase;
    }

    @PostMapping("/{consentId}/payments")
    public ResponseEntity<PaymentReceiptResponse> initiatePayment(
            @PathVariable String consentId,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @RequestHeader(value = INTERACTION_HEADER, required = false) String interactionId,
            @RequestBody(required = false) PaymentInitiationPayload payload,
            Authentication authentication
    ) {
        String resolvedInteraction = resolveInteractionId(interactionId);
        String clientId = extractClientId(authentication);
        String boundConsentId = extractBoundConsentId(authentication);

        PaymentInitiationBindingRequest domainRequest = new PaymentInitiationBindingRequest(
                consentId,
                idempotencyKey,
                payload == null ? null : payload.creditorAccount(),
                payload == null ? null : payload.amount(),
                payload == null ? null : payload.currency(),
                clientId,
                boundConsentId,
                resolvedInteraction
        );

        PaymentInitiationReceipt receipt = useCase.initiatePayment(domainRequest);
        return ResponseEntity.status(HttpStatus.CREATED)
                .header(INTERACTION_HEADER, resolvedInteraction)
                .body(PaymentReceiptResponse.from(receipt));
    }

    @ExceptionHandler(PaymentConsentBindingException.class)
    @ResponseStatus(HttpStatus.FORBIDDEN)
    public BindingErrorResponse handleBindingDenied(PaymentConsentBindingException ex) {
        return new BindingErrorResponse(ex.reasonCode(), ex.getMessage(), ex.auditId());
    }

    private static String extractClientId(Authentication authentication) {
        if (!(authentication instanceof JwtAuthenticationToken jwtAuth) || !authentication.isAuthenticated()) {
            return null;
        }
        Jwt jwt = jwtAuth.getToken();
        String clientId = jwt.getClaimAsString("client_id");
        if (clientId != null && !clientId.isBlank()) {
            return clientId.trim();
        }
        String azp = jwt.getClaimAsString("azp");
        if (azp != null && !azp.isBlank()) {
            return azp.trim();
        }
        return jwt.getSubject();
    }

    private static String extractBoundConsentId(Authentication authentication) {
        if (!(authentication instanceof JwtAuthenticationToken jwtAuth) || !authentication.isAuthenticated()) {
            return null;
        }
        return jwtAuth.getToken().getClaimAsString("consent_id");
    }

    private static String resolveInteractionId(String interactionId) {
        return interactionId == null || interactionId.isBlank()
                ? UUID.randomUUID().toString()
                : interactionId.trim();
    }

    public record PaymentInitiationPayload(String creditorAccount, BigDecimal amount, String currency) {
    }

    public record PaymentReceiptResponse(
            String paymentId,
            String consentId,
            String idempotencyKey,
            String creditorAccount,
            BigDecimal amount,
            String currency,
            String status,
            String auditId,
            Instant initiatedAt
    ) {
        static PaymentReceiptResponse from(PaymentInitiationReceipt receipt) {
            return new PaymentReceiptResponse(
                    receipt.paymentId(),
                    receipt.consentId(),
                    receipt.idempotencyKey(),
                    receipt.creditorAccount(),
                    receipt.amount(),
                    receipt.currency(),
                    receipt.status(),
                    receipt.auditId(),
                    receipt.initiatedAt()
            );
        }
    }

    public record BindingErrorResponse(String code, String message, String auditId) {
    }
}
