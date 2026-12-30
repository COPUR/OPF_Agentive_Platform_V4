package com.xbank.opf.party.infrastructure.adapter.in.web;

import com.xbank.opf.party.application.port.in.BindPaymentInitiationConsentUseCase;
import com.xbank.opf.party.domain.model.PaymentConsentBindingAuditRecord;
import com.xbank.opf.party.domain.model.PaymentConsentBindingException;
import com.xbank.opf.party.domain.model.PaymentInitiationBindingRequest;
import com.xbank.opf.party.domain.model.PaymentInitiationReceipt;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Open Finance PISP single-use payment initiation consent binding, idempotency, replay protection,
 * and tamper-evident audit trail controller (OPF-131 / OPF-136).
 */
@RestController
@RequestMapping("/open-banking/v3.1/pisp/consents")
public class PaymentInitiationBindingController {

    private static final String INTERACTION_HEADER = "X-FAPI-Interaction-ID";
    private static final String REPLAY_HEADER = "X-Idempotent-Replay";
    private static final String AUDIT_HASH_HEADER = "X-Audit-Chain-Hash";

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
        Jwt jwt = extractJwt(authentication);
        String clientId = extractClientId(jwt);
        String boundConsentId = jwt == null ? null : jwt.getClaimAsString("consent_id");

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
        HttpStatus status = receipt.idempotentReplay() ? HttpStatus.OK : HttpStatus.CREATED;
        return ResponseEntity.status(status)
                .header(INTERACTION_HEADER, resolvedInteraction)
                .header(REPLAY_HEADER, Boolean.toString(receipt.idempotentReplay()))
                .header(AUDIT_HASH_HEADER, receipt.auditHash())
                .body(PaymentReceiptResponse.from(receipt));
    }

    @GetMapping("/{consentId}/audit-trail")
    public ResponseEntity<AuditTrailResponse> getAuditTrail(
            @PathVariable String consentId,
            @RequestParam(value = "idempotencyKey", required = false) String idempotencyKey,
            @RequestHeader(value = INTERACTION_HEADER, required = false) String interactionId
    ) {
        String resolvedInteraction = resolveInteractionId(interactionId);
        List<PaymentConsentBindingAuditRecord> entries = (idempotencyKey != null && !idempotencyKey.isBlank())
                ? useCase.getAuditTrailByIdempotencyKey(idempotencyKey.trim()).stream()
                        .filter(entry -> Objects.equals(consentId, entry.consentId()))
                        .toList()
                : useCase.getAuditTrail(consentId);
        boolean chainVerified = useCase.verifyAuditIntegrity();
        String headHash = entries.isEmpty()
                ? PaymentConsentBindingAuditRecord.GENESIS_HASH
                : entries.get(entries.size() - 1).entryHash();
        return ResponseEntity.ok()
                .header(INTERACTION_HEADER, resolvedInteraction)
                .header(AUDIT_HASH_HEADER, headHash)
                .body(new AuditTrailResponse(consentId, chainVerified, entries.size(), entries));
    }

    @ExceptionHandler(PaymentConsentBindingException.class)
    public ResponseEntity<BindingErrorResponse> handleBindingDenied(PaymentConsentBindingException ex) {
        HttpStatus status = ex.isConflict() ? HttpStatus.CONFLICT : HttpStatus.FORBIDDEN;
        return ResponseEntity.status(status)
                .header(AUDIT_HASH_HEADER, ex.entryHash())
                .body(new BindingErrorResponse(ex.reasonCode(), ex.getMessage(), ex.auditId(), ex.entryHash()));
    }

    private static Jwt extractJwt(Authentication authentication) {
        if (authentication instanceof JwtAuthenticationToken jwtAuth && authentication.isAuthenticated()) {
            return jwtAuth.getToken();
        }
        return null;
    }

    private static String extractClientId(Jwt jwt) {
        if (jwt == null) {
            return null;
        }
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
            boolean idempotentReplay,
            String auditId,
            long auditSequence,
            String auditHash,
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
                    receipt.idempotentReplay(),
                    receipt.auditId(),
                    receipt.auditSequence(),
                    receipt.auditHash(),
                    receipt.initiatedAt()
            );
        }
    }

    public record AuditTrailResponse(
            String consentId,
            boolean chainVerified,
            int count,
            List<PaymentConsentBindingAuditRecord> entries
    ) {
    }

    public record BindingErrorResponse(String code, String message, String auditId, String auditHash) {
    }
}
