package com.xbank.opf.party.infrastructure.adapter.in.web;

import com.xbank.opf.party.application.port.in.ManageVrpBillingUseCase;
import com.xbank.opf.party.domain.model.ConsentNotFoundException;
import com.xbank.opf.party.domain.model.ConsentStateException;
import com.xbank.opf.party.domain.model.InvalidConsentScopeException;
import com.xbank.opf.party.domain.model.VrpBillPayment;
import com.xbank.opf.party.domain.model.VrpFeatureDisabledException;
import com.xbank.opf.party.domain.model.VrpIdempotencyConflictException;
import com.xbank.opf.party.domain.model.VrpLimitExceededException;
import com.xbank.opf.party.domain.model.VrpMandate;
import com.xbank.opf.party.domain.model.VrpPaymentNotFoundException;
import com.xbank.opf.party.domain.model.VrpStateConflictException;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.MissingRequestHeaderException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Open Finance OF-J2 Variable Recurring Payments (VRP) bills, subscriptions, refunds,
 * disputes, and internal operator HITL approval controller.
 */
@RestController
public class VrpBillingController {

    private static final String INTERACTION_HEADER = "X-FAPI-Interaction-ID";

    private final ManageVrpBillingUseCase manageVrpBillingUseCase;

    public VrpBillingController(ManageVrpBillingUseCase manageVrpBillingUseCase) {
        this.manageVrpBillingUseCase = manageVrpBillingUseCase;
    }

    @PostMapping("/open-banking/v3.1/vrp/mandates")
    public ResponseEntity<MandateResponse> registerMandate(
            @RequestHeader("X-Consent-ID") String consentId,
            @RequestHeader(value = INTERACTION_HEADER, required = false) String interactionId,
            @RequestBody MandateRequest request
    ) {
        if (request == null) {
            throw new IllegalArgumentException("VRP mandate payload is required");
        }
        VrpMandate mandate = manageVrpBillingUseCase.registerMandate(
                consentId,
                request.maxSinglePaymentAmount(),
                request.periodicLimitAmount(),
                request.currency(),
                request.creditorAllowList()
        );
        return ResponseEntity.status(HttpStatus.CREATED)
                .header(INTERACTION_HEADER, resolveInteractionId(interactionId))
                .body(MandateResponse.from(mandate));
    }

    @GetMapping("/open-banking/v3.1/vrp/mandates")
    public ResponseEntity<MandateResponse> getMandate(
            @RequestHeader("X-Consent-ID") String consentId,
            @RequestHeader(value = INTERACTION_HEADER, required = false) String interactionId
    ) {
        return ResponseEntity.ok()
                .header(INTERACTION_HEADER, resolveInteractionId(interactionId))
                .body(MandateResponse.from(manageVrpBillingUseCase.getMandate(consentId)));
    }

    @PostMapping("/open-banking/v3.1/vrp/payments")
    public ResponseEntity<PaymentResponse> submitBillPayment(
            @RequestHeader("X-Consent-ID") String consentId,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @RequestHeader(value = INTERACTION_HEADER, required = false) String interactionId,
            @RequestBody BillPaymentRequest request
    ) {
        if (request == null) {
            throw new IllegalArgumentException("VRP payment payload is required");
        }
        VrpBillPayment payment = manageVrpBillingUseCase.submitBillPayment(
                consentId,
                idempotencyKey,
                request.creditorId(),
                request.billReference(),
                request.amount(),
                request.currency()
        );
        HttpStatus status = switch (payment.status()) {
            case AWAITING_HITL -> HttpStatus.ACCEPTED;
            case SETTLED, REFUNDED, DISPUTED -> HttpStatus.CREATED;
        };
        return ResponseEntity.status(status)
                .header(INTERACTION_HEADER, resolveInteractionId(interactionId))
                .body(PaymentResponse.from(payment));
    }

    @GetMapping("/open-banking/v3.1/vrp/payments")
    public ResponseEntity<PaymentListResponse> listPayments(
            @RequestHeader("X-Consent-ID") String consentId,
            @RequestHeader(value = INTERACTION_HEADER, required = false) String interactionId
    ) {
        List<PaymentResponse> items = manageVrpBillingUseCase.listPayments(consentId).stream()
                .map(PaymentResponse::from)
                .toList();
        return ResponseEntity.ok()
                .header(INTERACTION_HEADER, resolveInteractionId(interactionId))
                .body(new PaymentListResponse(items, items.size()));
    }

    @PostMapping("/open-banking/v3.1/vrp/payments/{paymentId}/refund")
    public ResponseEntity<PaymentResponse> refundPayment(
            @PathVariable String paymentId,
            @RequestHeader("X-Consent-ID") String consentId,
            @RequestHeader(value = INTERACTION_HEADER, required = false) String interactionId
    ) {
        VrpBillPayment payment = manageVrpBillingUseCase.refundPayment(consentId, paymentId);
        return ResponseEntity.ok()
                .header(INTERACTION_HEADER, resolveInteractionId(interactionId))
                .body(PaymentResponse.from(payment));
    }

    @PostMapping("/open-banking/v3.1/vrp/payments/{paymentId}/dispute")
    public ResponseEntity<PaymentResponse> disputePayment(
            @PathVariable String paymentId,
            @RequestHeader("X-Consent-ID") String consentId,
            @RequestHeader(value = INTERACTION_HEADER, required = false) String interactionId,
            @RequestBody DisputeRequest request
    ) {
        String reason = request == null ? null : request.reason();
        VrpBillPayment payment = manageVrpBillingUseCase.disputePayment(consentId, paymentId, reason);
        return ResponseEntity.ok()
                .header(INTERACTION_HEADER, resolveInteractionId(interactionId))
                .body(PaymentResponse.from(payment));
    }

    @PostMapping("/internal/sca/vrp/payments/{paymentId}/hitl-approve")
    public ResponseEntity<PaymentResponse> approveNewCreditorHitl(
            @PathVariable String paymentId,
            @RequestHeader(value = INTERACTION_HEADER, required = false) String interactionId,
            @RequestBody(required = false) HitlApproveRequest request,
            Authentication authentication
    ) {
        String operatorId = (request != null && request.operatorId() != null && !request.operatorId().isBlank())
                ? request.operatorId()
                : (authentication != null ? authentication.getName() : "hitl-operator");
        VrpBillPayment payment = manageVrpBillingUseCase.approveNewCreditorHitl(paymentId, operatorId);
        return ResponseEntity.ok()
                .header(INTERACTION_HEADER, resolveInteractionId(interactionId))
                .body(PaymentResponse.from(payment));
    }

    @ExceptionHandler(ConsentNotFoundException.class)
    @ResponseStatus(HttpStatus.NOT_FOUND)
    public ErrorResponse handleConsentNotFound(ConsentNotFoundException ex) {
        return new ErrorResponse("CONSENT_NOT_FOUND", ex.getMessage());
    }

    @ExceptionHandler(VrpPaymentNotFoundException.class)
    @ResponseStatus(HttpStatus.NOT_FOUND)
    public ErrorResponse handlePaymentNotFound(VrpPaymentNotFoundException ex) {
        return new ErrorResponse("VRP_PAYMENT_NOT_FOUND", ex.getMessage());
    }

    @ExceptionHandler(ConsentStateException.class)
    @ResponseStatus(HttpStatus.CONFLICT)
    public ErrorResponse handleConsentState(ConsentStateException ex) {
        return new ErrorResponse("CONSENT_STATE_CONFLICT", ex.getMessage());
    }

    @ExceptionHandler(VrpStateConflictException.class)
    @ResponseStatus(HttpStatus.CONFLICT)
    public ErrorResponse handleVrpConflict(VrpStateConflictException ex) {
        return new ErrorResponse("VRP_STATE_CONFLICT", ex.getMessage());
    }

    @ExceptionHandler(VrpIdempotencyConflictException.class)
    @ResponseStatus(HttpStatus.CONFLICT)
    public ErrorResponse handleIdempotencyConflict(VrpIdempotencyConflictException ex) {
        return new ErrorResponse("IDEMPOTENCY_CONFLICT", ex.getMessage());
    }

    @ExceptionHandler(InvalidConsentScopeException.class)
    @ResponseStatus(HttpStatus.FORBIDDEN)
    public ErrorResponse handleInsufficientScope(InvalidConsentScopeException ex) {
        return new ErrorResponse("CONSENT_SCOPE_INSUFFICIENT", ex.getMessage());
    }

    @ExceptionHandler(VrpLimitExceededException.class)
    @ResponseStatus(HttpStatus.UNPROCESSABLE_ENTITY)
    public ErrorResponse handleLimitExceeded(VrpLimitExceededException ex) {
        return new ErrorResponse("VRP_LIMIT_EXCEEDED", ex.getMessage());
    }

    @ExceptionHandler(VrpFeatureDisabledException.class)
    @ResponseStatus(HttpStatus.SERVICE_UNAVAILABLE)
    public ErrorResponse handleFeatureDisabled(VrpFeatureDisabledException ex) {
        return new ErrorResponse("VRP_FEATURE_DISABLED", ex.getMessage());
    }

    @ExceptionHandler({MissingRequestHeaderException.class, IllegalArgumentException.class})
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public ErrorResponse handleBadRequest(Exception ex) {
        return new ErrorResponse("INVALID_VRP_REQUEST", ex.getMessage());
    }

    private static String resolveInteractionId(String interactionId) {
        return interactionId == null || interactionId.isBlank()
                ? UUID.randomUUID().toString()
                : interactionId.trim();
    }

    public record MandateRequest(
            BigDecimal maxSinglePaymentAmount,
            BigDecimal periodicLimitAmount,
            String currency,
            Set<String> creditorAllowList
    ) {
    }

    public record BillPaymentRequest(
            String creditorId,
            String billReference,
            BigDecimal amount,
            String currency
    ) {
    }

    public record DisputeRequest(String reason) {
    }

    public record HitlApproveRequest(String operatorId) {
    }

    public record MandateResponse(
            String consentId,
            BigDecimal maxSinglePaymentAmount,
            BigDecimal periodicLimitAmount,
            BigDecimal spentInPeriod,
            BigDecimal remainingPeriodicLimit,
            String currency,
            Set<String> creditorAllowList,
            long version
    ) {
        static MandateResponse from(VrpMandate mandate) {
            return new MandateResponse(
                    mandate.consentId(),
                    mandate.maxSinglePaymentAmount(),
                    mandate.periodicLimitAmount(),
                    mandate.spentInPeriod(),
                    mandate.remainingPeriodicLimit(),
                    mandate.currency(),
                    mandate.creditorAllowList(),
                    mandate.version()
            );
        }
    }

    public record PaymentResponse(
            String paymentId,
            String consentId,
            String idempotencyKey,
            String creditorId,
            String billReference,
            BigDecimal amount,
            String currency,
            String status,
            boolean hitlRequired,
            String hitlApprovedBy,
            String disputeReason,
            long version,
            Instant createdAt,
            Instant updatedAt
    ) {
        static PaymentResponse from(VrpBillPayment payment) {
            return new PaymentResponse(
                    payment.paymentId(),
                    payment.consentId(),
                    payment.idempotencyKey(),
                    payment.creditorId(),
                    payment.billReference(),
                    payment.amount(),
                    payment.currency(),
                    payment.status().name(),
                    payment.hitlRequired(),
                    payment.hitlApprovedBy(),
                    payment.disputeReason(),
                    payment.version(),
                    payment.createdAt(),
                    payment.updatedAt()
            );
        }
    }

    public record PaymentListResponse(List<PaymentResponse> items, int count) {
    }

    public record ErrorResponse(String code, String message) {
    }
}
